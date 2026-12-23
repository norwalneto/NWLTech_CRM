import os
import sys
import unittest
from contextlib import ExitStack
from pathlib import Path
from unittest.mock import patch

from argon2 import PasswordHasher

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from ambiente import EMAIL_ADMIN, MUTACAO, SENHA_ADMIN, preparar_teste

SENHA_TESTE = "senha-ficticia-do-revisor"


class DemonstracaoTests(unittest.TestCase):
    def setUp(self):
        contexto = ExitStack()
        self.addCleanup(contexto.close)
        self.cliente, self.store, self.app = preparar_teste(contexto, {
            "CRM_REVIEW_DEMO_PASSWORD_HASH": PasswordHasher().hash(SENHA_TESTE),
        })

    def _entrar(self, prefixo, usuario, senha):
        return self.cliente.post(prefixo + "/api/auth/login", headers=MUTACAO,
                                 json={"email": usuario, "senha": senha})

    def test_conta_sem_email_acessa_so_os_recursos_da_demonstracao(self):
        from autenticacao import COOKIE, COOKIE_DEMONSTRACAO

        self.store.registrar_mensagem(
            telefone="5581999999900", texto="Conversa fictícia da produção", direcao="received",
        )
        self.assertEqual(self._entrar("", "admin", SENHA_TESTE).status_code, 401)
        retorno = self._entrar("/revisao", "admin", SENHA_TESTE)
        self.assertEqual(retorno.status_code, 200, retorno.text)
        self.assertEqual(retorno.json(), {"email": "admin", "papel": "revisor", "revisao": True, "pode_buscar": False})
        self.assertIn(COOKIE_DEMONSTRACAO, self.cliente.cookies)
        self.assertEqual(self.cliente.get("/api/auth/sessao").status_code, 401)
        self.assertEqual(self.cliente.get("/api/whatsapp/conversas").status_code, 401)

        self.assertEqual(self.cliente.get("/revisao/api/whatsapp/conversas").json()["conversas"], [])
        self.assertEqual(self.cliente.post("/revisao/api/buscar", headers=MUTACAO, json={}).status_code, 404)
        self.assertEqual(self.cliente.get("/revisao/api/leads").status_code, 404)
        self.assertEqual(self.cliente.get("/revisao/api/whatsapp/config").status_code, 404)
        senha = self.cliente.post("/revisao/api/auth/senha", headers=MUTACAO,
                                  json={"senha_atual": SENHA_TESTE, "nova_senha": "outra-senha-ficticia"})
        self.assertEqual(senha.status_code, 403)
        self.assertEqual(self.cliente.get("/revisao/api/auth/opcoes").json(),
                         {"cadastro": True, "recuperacao": False})

        self.assertEqual(self._entrar("", EMAIL_ADMIN, SENHA_ADMIN).status_code, 200)
        self.assertIn(COOKIE, self.cliente.cookies)
        self.assertIn(COOKIE_DEMONSTRACAO, self.cliente.cookies)
        self.assertEqual(self.cliente.get("/api/whatsapp/conversas").json()["total"], 1)
        self.assertEqual(self.cliente.post("/revisao/api/auth/sair", headers=MUTACAO).status_code, 204)
        self.assertEqual(self.cliente.get("/revisao/api/auth/sessao").status_code, 401)
        self.assertEqual(self.cliente.get("/api/auth/sessao").status_code, 200)

    def test_cadastro_com_usuario_e_senha_funciona_sem_smtp(self):
        rota = "/revisao/api/auth/registrar"
        opcoes = self.cliente.get("/api/auth/opcoes").json()
        self.assertTrue(opcoes["demonstracao"])
        self.assertTrue(opcoes["cadastro_demonstracao"])

        self.assertEqual(self.cliente.post(rota, json={"usuario": "Revisor.Meta", "senha": "Teste123"}).status_code, 403)
        self.assertEqual(self.cliente.post(rota, headers=MUTACAO,
                                          json={"usuario": "dono@example.com", "senha": "Teste123"}).status_code, 422)
        self.assertEqual(self.cliente.post(rota, headers=MUTACAO,
                                          json={"usuario": "Revisor.Meta", "senha": "curta"}).status_code, 422)
        self.assertEqual(self.cliente.post(rota, headers=MUTACAO,
                                          json={"usuario": "ADMIN", "senha": "Teste123"}).status_code, 409)
        cadastro = {"usuario": " Revisor.Meta ", "senha": "Teste123", "papel": "admin"}
        retorno = self.cliente.post(rota, headers=MUTACAO, json=cadastro)
        self.assertEqual(retorno.status_code, 201, retorno.text)
        self.assertEqual(retorno.json(), {"usuario": "revisor.meta"})
        self.assertEqual(self.cliente.post(rota, headers=MUTACAO, json=cadastro).status_code, 409)
        self.assertEqual(self.cliente.post("/api/auth/registrar", headers=MUTACAO, json=cadastro).status_code, 404)

        acesso = self.cliente.post("/revisao/api/auth/login", headers=MUTACAO,
                                   json={"usuario": "Revisor.Meta", "senha": "Teste123"})
        self.assertEqual(acesso.status_code, 200, acesso.text)
        self.assertEqual(acesso.json()["papel"], "revisor")
        self.assertFalse(acesso.json()["pode_buscar"])
        self.assertEqual(self.cliente.post("/api/buscar", headers=MUTACAO, json={"nicho": "x"}).status_code, 401)
        self.assertEqual(self.cliente.post("/revisao/api/buscar", headers=MUTACAO, json={}).status_code, 404)
        self.assertEqual(self.cliente.post("/revisao/api/auth/senha", headers=MUTACAO,
                                          json={"senha_atual": "Teste123", "nova_senha": "Outro456"}).status_code, 204)
        self.assertEqual(self.cliente.get("/revisao/api/auth/sessao").status_code, 401)
        acesso = self.cliente.post("/revisao/api/auth/login", headers=MUTACAO,
                                   json={"usuario": "revisor.meta", "senha": "Outro456"})
        self.assertEqual(acesso.status_code, 200)

    def test_pode_fechar_o_cadastro_sem_bloquear_o_login(self):
        with patch.dict(os.environ, {"CRM_REVIEW_SIGNUP": "0"}):
            self.assertFalse(self.cliente.get("/api/auth/opcoes").json()["cadastro_demonstracao"])
            self.assertFalse(self.cliente.get("/revisao/api/auth/opcoes").json()["cadastro"])
            self.assertEqual(self.cliente.post("/revisao/api/auth/registrar", headers=MUTACAO,
                                              json={"usuario": "revisor01", "senha": "Teste123"}).status_code, 403)
            self.assertEqual(self._entrar("/revisao", "admin", SENHA_TESTE).status_code, 200)

    def test_banco_invalido_deixa_a_demonstracao_indisponivel(self):
        from main import demonstracao

        with patch.dict(os.environ, {"CRM_REVIEW_DATABASE_URL": os.environ["DATABASE_URL"]}):
            demonstracao.preparar()
        self.assertEqual(self._entrar("/revisao", "admin", SENHA_TESTE).status_code, 503)
        self.assertEqual(self._entrar("", EMAIL_ADMIN, SENHA_ADMIN).status_code, 200)


if __name__ == "__main__":
    unittest.main()
