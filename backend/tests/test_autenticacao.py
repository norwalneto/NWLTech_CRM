import json
import os
import re
import sys
import time
import unittest
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from fastapi.testclient import TestClient
from sqlalchemy import delete, select, update

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from ambiente import EMAIL_ADMIN, MUTACAO, ORIGEM, SENHA_ADMIN, preparar_teste

REVISOR = "revisor@example.com"
SENHA_REVISOR = "senha-provisoria-ficticia-2026"
SMTP = {
    "CRM_SMTP_HOST": "smtp.gmail.com", "CRM_SMTP_PORT": "587", "CRM_SMTP_TLS": "starttls",
    "CRM_SMTP_USERNAME": "crm@example.com", "CRM_SMTP_PASSWORD": "xxxx yyyy zzzz wwwq",
    "CRM_EMAIL_FROM": "NWL Tech CRM <crm@example.com>",
}


class AutenticacaoTests(unittest.TestCase):
    def setUp(self):
        self.stack = ExitStack()
        self.addCleanup(self.stack.close)
        self.cliente, self.store, self.app = preparar_teste(self.stack, {
            **SMTP, "CRM_REVIEW_MODE": "1", "CRM_REVIEW_RECIPIENTS": "+5581980000001",
        })

    def login(self, email=EMAIL_ADMIN, senha=SENHA_ADMIN):
        return self.cliente.post("/api/auth/login", headers=MUTACAO, json={"email": email, "senha": senha})

    def solicitar(self, email=REVISOR, finalidade="cadastro"):
        return self.cliente.post("/api/auth/codigo", headers=MUTACAO, json={"email": email, "finalidade": finalidade})

    def confirmar(self, codigo, email=REVISOR, finalidade="cadastro", senha=SENHA_REVISOR):
        return self.cliente.post("/api/auth/confirmar", headers=MUTACAO,
                                 json={"email": email, "finalidade": finalidade, "codigo": codigo, "senha": senha})

    def pegar_codigo(self, email=REVISOR, finalidade="cadastro"):
        with patch("cadastro.smtplib.SMTP") as mock:
            resposta = self.solicitar(email, finalidade)
        self.assertEqual(resposta.status_code, 202, resposta.text)
        mock.assert_called_once_with("smtp.gmail.com", 587, timeout=8)
        smtp = mock.return_value.__enter__.return_value
        smtp.starttls.assert_called_once()
        smtp.login.assert_called_once_with("crm@example.com", "xxxxyyyyzzzzwwwq")
        mensagem = smtp.send_message.call_args.args[0]
        self.assertEqual(mensagem["To"], email)
        codigo = re.search(r"[0-9]{6}", mensagem.get_content()).group()
        self.assertNotIn(codigo, resposta.text)
        return codigo

    def test_buscador_exige_admin_e_email_da_lista(self):
        self.assertEqual(self.login().status_code, 200)
        with patch.dict(os.environ, {"CRM_REVIEW_MODE": "0", "CRM_SEARCH_ALLOWED_EMAILS": "outro@example.com"}):
            self.assertFalse(self.cliente.get("/api/auth/sessao").json()["pode_buscar"])
            bloqueio = self.cliente.post("/api/buscar", headers=MUTACAO, json={"nicho": "teste", "cidade": "Recife"})
            self.assertEqual(bloqueio.status_code, 403)

        with patch.dict(os.environ, {"CRM_REVIEW_MODE": "0", "CRM_SEARCH_ALLOWED_EMAILS": f" OUTRO@EXAMPLE.COM, {EMAIL_ADMIN} "}):
            self.assertTrue(self.cliente.get("/api/auth/sessao").json()["pode_buscar"])
            valida = self.cliente.post("/api/buscar", headers=MUTACAO, json={"nicho": ""})
            self.assertEqual(valida.status_code, 400)
            self.assertIn("palavra-chave", valida.json()["detail"])

    def test_migracao_preserva_senha_inicial_e_exige_admin_para_publicar(self):
        import autenticacao as auth

        with self.store.sessoes().begin() as db:
            db.execute(delete(auth.Usuario))
        self.assertEqual(self.cliente.get("/readyz").status_code, 503)

        senha_inicial = "senha-legada"
        with patch.dict(os.environ, {
            "CRM_ADMIN_PASSWORD_HASH": "",
            "CRM_ADMIN_BOOTSTRAP_PASSWORD": senha_inicial,
        }):
            auth.inicializar_admin()
        self.assertEqual(self.cliente.get("/readyz").status_code, 200)
        self.assertEqual(self.login(senha=senha_inicial).status_code, 200)

        with patch.dict(os.environ, {
            "CRM_ADMIN_PASSWORD_HASH": "",
            "CRM_ADMIN_BOOTSTRAP_PASSWORD": "senha-ignorada",
        }):
            auth.inicializar_admin()
        self.assertEqual(self.login(senha="senha-ignorada").status_code, 401)
        self.assertEqual(self.login(senha=senha_inicial).status_code, 200)
        with self.store.sessoes()() as db:
            self.assertTrue(db.get(auth.Usuario, "admin").senha_hash.startswith("$argon2id$"))

    def test_sessao_revogavel_opaca_e_mutacoes_com_origem(self):
        import autenticacao as auth
        self.assertEqual(self.cliente.get("/api/leads").status_code, 401)
        self.assertEqual(self.cliente.get("/api/status", headers={"Authorization": "Bearer legado"}).status_code, 401)
        self.assertEqual(self.cliente.post("/api/auth/login", json={"email": EMAIL_ADMIN, "senha": SENHA_ADMIN}).status_code, 403)
        retorno = self.login()
        self.assertEqual(retorno.status_code, 200, retorno.text)
        for atributo in ("HttpOnly", "Secure", "SameSite=lax", "Path=/"):
            self.assertIn(atributo, retorno.headers["set-cookie"])
        token_antigo = self.cliente.cookies.get(auth.COOKIE)
        with self.store.sessoes()() as db:
            self.assertIsNotNone(db.get(auth.Sessao, auth.digest(token_antigo)))
            self.assertIsNone(db.get(auth.Sessao, token_antigo))
        self.assertEqual(self.cliente.post("/api/leads", headers={
            **MUTACAO, "Origin": "https://alheio.example.com",
        }, json={"nome": "Tentativa"}).status_code, 403)
        self.assertEqual(self.cliente.post("/api/leads", headers=MUTACAO, json={"nome": "Cliente de teste"}).status_code, 200)
        self.assertEqual(self.login().status_code, 200)
        with TestClient(self.app, base_url=ORIGEM) as outra:
            outra.cookies.set(auth.COOKIE, token_antigo)
            self.assertEqual(outra.get("/api/leads").status_code, 401)
        novo_token = self.cliente.cookies.get(auth.COOKIE)
        sair = self.cliente.post("/api/auth/sair", headers=MUTACAO)
        self.assertEqual(sair.status_code, 204, sair.text)
        with TestClient(self.app, base_url=ORIGEM) as outra:
            outra.cookies.set(auth.COOKIE, novo_token)
            self.assertEqual(outra.get("/api/auth/sessao").status_code, 401)

    def test_codigo_unico_e_restricoes_do_revisor(self):
        import autenticacao as auth
        import cadastro

        codigo = self.pegar_codigo()
        with self.store.sessoes()() as db:
            self.assertNotEqual(db.scalar(select(cadastro.Codigo)).codigo_hash, codigo)
        self.assertEqual(self.login(REVISOR, SENHA_REVISOR).status_code, 401)
        resposta = self.confirmar(codigo)
        self.assertEqual(resposta.status_code, 200, resposta.text)
        self.assertEqual(self.confirmar(codigo).status_code, 400)
        retorno = self.login(REVISOR, SENHA_REVISOR)
        self.assertEqual(retorno.json()["papel"], "revisor")
        self.assertEqual(self.cliente.get("/api/whatsapp/conversas").status_code, 200)
        self.assertEqual(self.cliente.get("/api/leads").json(), {"total": 0, "leads": []})
        self.assertEqual(self.cliente.post("/api/buscar", headers=MUTACAO, json={"nicho": "teste"}).status_code, 403)
        self.assertEqual(self.cliente.get("/api/ia/config").status_code, 200)
        self.assertEqual(self.cliente.get("/api/whatsapp/config").status_code, 200)
        self.assertEqual(self.cliente.post("/api/whatsapp/config", headers=MUTACAO, json={"waba_id": "12345"}).status_code, 200)
        with patch.dict(os.environ, {"CRM_REVIEW_MODE": "0"}):
            self.assertEqual(self.cliente.get("/api/auth/sessao").status_code, 401)
        with self.store.sessoes().begin() as db:
            db.execute(update(auth.Usuario).where(auth.Usuario.email == REVISOR).values(expira_em=int(time.time()) - 1))
        self.assertEqual(self.cliente.get("/api/auth/sessao").status_code, 401)

    def test_codigo_expirado_e_limite_de_tentativas(self):
        import cadastro
        codigo = self.pegar_codigo()
        errado = "111111" if codigo != "111111" else "222222"
        for _ in range(5):
            self.assertEqual(self.confirmar(errado).status_code, 400)
        self.assertEqual(self.confirmar(codigo).status_code, 400)
        with self.store.sessoes().begin() as db:
            db.execute(update(cadastro.Codigo).values(expira_em=1, tentativas=0))
        self.assertEqual(self.confirmar(codigo).status_code, 400)

    def test_duas_confirmacoes_concorrentes_so_criam_uma_conta(self):
        codigo = self.pegar_codigo()
        with ThreadPoolExecutor(max_workers=2) as pool:
            respostas = list(pool.map(self.confirmar, [codigo, codigo]))
        self.assertEqual(sorted(resposta.status_code for resposta in respostas), [200, 400])

    def test_codigo_para_cadastro_fica_restrito_ao_ambiente(self):
        with patch.dict(os.environ, {"CRM_REVIEW_SIGNUP": "0"}):
            self.assertFalse(self.cliente.get("/api/auth/opcoes").json()["cadastro"])
            self.assertEqual(self.solicitar().status_code, 403)
        with patch.dict(os.environ, {"CRM_REVIEW_MODE": "0"}):
            self.assertEqual(self.solicitar().status_code, 403)

    def test_codigo_recuperacao_revoga_sessoes_e_preserva_papel(self):
        self.assertEqual(self.login().status_code, 200)
        codigo = self.pegar_codigo(EMAIL_ADMIN, "recuperacao")
        self.assertEqual(self.confirmar(codigo, EMAIL_ADMIN, "cadastro").status_code, 400)
        self.assertEqual(self.confirmar(codigo, EMAIL_ADMIN, "recuperacao").status_code, 200)
        self.assertEqual(self.cliente.get("/api/auth/sessao").status_code, 401)
        self.assertEqual(self.login().status_code, 401)
        resposta = self.login(EMAIL_ADMIN, SENHA_REVISOR)
        self.assertEqual(resposta.json().get("papel"), "admin")

    def test_limite_de_login_e_higiene_de_erros(self):
        senha = "senha-muito-privada-" * 10
        erro = self.login(senha=senha)
        self.assertEqual(erro.status_code, 422)
        self.assertNotIn(senha, erro.text)
        for _ in range(10):
            resposta = self.login(senha="invalida")
            self.assertEqual(resposta.status_code, 401)
        resposta = self.login()
        self.assertEqual(resposta.status_code, 429)
        self.assertIn("retry-after", resposta.headers)

    def test_troca_de_senha_invalida_codigo_anterior_e_sessao(self):
        self.assertEqual(self.login().status_code, 200)
        codigo = self.pegar_codigo(EMAIL_ADMIN, "recuperacao")
        resposta = self.cliente.post("/api/auth/senha", headers=MUTACAO,
                                    json={"senha_atual": SENHA_ADMIN, "nova_senha": SENHA_REVISOR})
        self.assertEqual(resposta.status_code, 204, resposta.text)
        self.assertEqual(self.cliente.get("/api/auth/sessao").status_code, 401)
        self.assertEqual(self.confirmar(codigo, EMAIL_ADMIN, "recuperacao").status_code, 400)

    def test_credenciais_whatsapp_cifradas_e_id_vinculado_a_conta(self):
        self.assertEqual(self.login().status_code, 200)
        dados = {
            "phone_number_id": "43210", "waba_id": "56789",
            "access_token": "teste-token-privado-123", "app_secret": "teste-app-secret-1234567",
            "verify_token": "teste-verify-token-1234567",
        }
        retorno = self.cliente.post("/api/whatsapp/config", headers=MUTACAO, json=dados)
        self.assertEqual(retorno.status_code, 200, retorno.text)
        preferencias = json.dumps(self.store.ler_preferencia("whatsapp_meta"))
        for nome in ("access_token", "app_secret", "verify_token"):
            self.assertNotIn(dados[nome], retorno.text)
            self.assertNotIn(dados[nome], preferencias)
        mock = SimpleNamespace(ok=True, json=lambda: {"data": [{"id": "43210", "display_phone_number": "+1 555"}]})
        vazio = SimpleNamespace(ok=True, json=lambda: {"data": []})
        with patch("whatsapp_config.requests.get", side_effect=[mock, vazio]) as meta:
            resultado = self.cliente.post("/api/whatsapp/config/testar", headers=MUTACAO)
        self.assertEqual(resultado.json()["telefone"], "+1 555")
        self.assertIs(resultado.json()["inscricao"], False)
        self.assertTrue(meta.call_args_list[0].args[0].endswith("/56789/phone_numbers"))
        self.assertTrue(meta.call_args_list[1].args[0].endswith("/56789/subscribed_apps"))
        apps = SimpleNamespace(ok=True, json=lambda: {"data": [{"whatsapp_business_api_data": {"id": "123456"}}]})
        identidade = SimpleNamespace(ok=True, json=lambda: {"data": {"is_valid": True, "app_id": "123456"}})
        with patch("whatsapp_config.requests.get", side_effect=[mock, apps, identidade]):
            resultado = self.cliente.post("/api/whatsapp/config/testar", headers=MUTACAO)
        self.assertIs(resultado.json()["inscricao"], True)
        recusado = SimpleNamespace(ok=False, json=lambda: {"error": {"code": 190}})
        with patch("whatsapp_config.requests.get", side_effect=[mock, recusado]):
            resultado = self.cliente.post("/api/whatsapp/config/testar", headers=MUTACAO)
        self.assertIsNone(resultado.json()["inscricao"])
        self.assertIn("Token recusado", resultado.json()["aviso_inscricao"])
        ativo = SimpleNamespace(ok=True, json=lambda: {"success": True})
        with patch("whatsapp_config.requests.get", return_value=mock), \
                patch("whatsapp_config.requests.post", return_value=ativo) as meta:
            resultado = self.cliente.post("/api/whatsapp/config/ativar-recebimento", headers=MUTACAO)
        self.assertIs(resultado.json()["inscricao"], True)
        self.assertTrue(meta.call_args.args[0].endswith("/56789/subscribed_apps"))
        self.assertEqual(meta.call_args.kwargs["headers"]["Authorization"], "Bearer " + dados["access_token"])
        self.assertNotIn(dados["access_token"], resultado.text)
        self.assertEqual(self.cliente.post("/api/whatsapp/config/ativar-recebimento").status_code, 403)
        self.assertEqual(self.cliente.post("/webhook", json={}).status_code, 403)
        self.assertEqual(self.cliente.post("/api/whatsapp/enviar", headers=MUTACAO,
                                           json={"telefone": "+5581980000002", "mensagem": "Teste"}).status_code, 403)

    def test_falha_smtp_descarta_codigo(self):
        import cadastro
        with patch("cadastro.smtplib.SMTP", side_effect=OSError("erro de teste")):
            self.assertEqual(self.solicitar().status_code, 503)
        with self.store.sessoes()() as db:
            self.assertIsNone(db.scalar(select(cadastro.Codigo)))

    def test_revisao_exige_banco_distinto(self):
        import database
        with patch.dict(os.environ, {"CRM_REVIEW_DATABASE_URL": ""}):
            with self.assertRaises(RuntimeError):
                database.obter_url_banco_railway()
        with patch.dict(os.environ, {"CRM_REVIEW_DATABASE_URL": os.environ["DATABASE_URL"]}):
            with self.assertRaises(RuntimeError):
                database.obter_url_banco_railway()


if __name__ == "__main__":
    unittest.main()
