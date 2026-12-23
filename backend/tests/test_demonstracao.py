import hmac
import json
import os
import sys
import unittest
from contextlib import ExitStack
from pathlib import Path
from unittest.mock import patch
from types import SimpleNamespace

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

    def _cadastrar_e_entrar(self, usuario):
        dados = {"usuario": usuario, "senha": SENHA_TESTE}
        cadastro = self.cliente.post("/revisao/api/auth/registrar", headers=MUTACAO, json=dados)
        self.assertEqual(cadastro.status_code, 201, cadastro.text)
        acesso = self.cliente.post("/revisao/api/auth/login", headers=MUTACAO, json=dados)
        self.assertEqual(acesso.status_code, 200, acesso.text)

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
        self.assertEqual(self.cliente.get("/revisao/api/leads").json(), {"total": 0, "leads": []})
        self.assertEqual(self.cliente.get("/revisao/api/whatsapp/config").status_code, 200)
        self.assertEqual(self.cliente.post("/revisao/api/whatsapp/config", headers=MUTACAO, json={}).status_code, 403)
        self.assertEqual(self.cliente.post("/revisao/api/whatsapp/config/ativar-recebimento", headers=MUTACAO).status_code, 403)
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

    def test_leads_de_revisao_sao_privados_entre_contas_e_producao(self):
        leads = "/revisao/api/leads"
        self.assertEqual(self.cliente.get(leads).status_code, 401)
        self.assertEqual(self._entrar("", EMAIL_ADMIN, SENHA_ADMIN).status_code, 200)
        producao = self.cliente.post("/api/leads", headers=MUTACAO, json={"nome": "Cliente da operação"})
        cliente_producao = producao.json()["leads"][0]

        self._cadastrar_e_entrar("teste.pipeline")
        self.assertEqual(self.cliente.get(leads).json()["total"], 0)
        cadastro = self.cliente.post(leads, headers=MUTACAO, json={"nome": "Cliente da demonstração"})
        self.assertEqual(cadastro.status_code, 200, cadastro.text)
        lead = cadastro.json()["leads"][0]
        rota = f"{leads}/{lead['id']}"
        alteracao = self.cliente.put(rota, headers=MUTACAO, json={"cidade": "Recife", "nome": "Projeto de teste"})
        self.assertEqual(alteracao.json()["lead"]["nome"], "Projeto de teste")
        self.assertEqual(alteracao.json()["lead"]["cidade"], "Recife")
        fase = self.cliente.patch(rota, headers=MUTACAO, json={"status_kanban": "FECHADO"})
        self.assertEqual(fase.json()["lead"]["status_kanban"], "FECHADO")
        self.assertEqual(self.cliente.get(leads, params={"status": "FECHADO"}).json()["total"], 1)
        csv = self.cliente.get(leads + "/exportar/csv").text
        self.assertIn("Projeto de teste", csv)
        self.assertNotIn(cliente_producao["nome"], csv)
        self.assertEqual(self.cliente.delete(f"{leads}/{cliente_producao['id']}", headers=MUTACAO).status_code, 404)

        self._cadastrar_e_entrar("outro.revisor")
        self.assertEqual(self.cliente.get(leads).json()["total"], 0)
        self.assertEqual(self.cliente.patch(rota, headers=MUTACAO, json={"status_kanban": "NOVO"}).status_code, 404)
        self.assertEqual(self.cliente.delete(rota, headers=MUTACAO).status_code, 404)
        self.assertEqual(self.cliente.delete(leads + "/limpar-sem-telefone", headers=MUTACAO).json()["removidos"], 0)
        self.cliente.post("/revisao/api/auth/login", headers=MUTACAO,
                          json={"usuario": "teste.pipeline", "senha": SENHA_TESTE})
        self.assertEqual(self.cliente.delete(rota, headers=MUTACAO).json()["leads"], [])
        self.assertEqual(self.cliente.get("/api/leads").json()["leads"], [cliente_producao])

    def test_ia_da_demonstracao_usa_ajustes_e_chave_da_conta(self):
        config = "/revisao/api/ia/config"
        simulador = "/revisao/api/ia/testar"
        chave = "sk-ficticia-conta-revisao-1234"
        self.assertEqual(self.cliente.get(config).status_code, 401)
        self._cadastrar_e_entrar("teste.ia")
        with patch.dict(os.environ, {"OPENAI_API_KEY": "sk-ficticia-producao-1234"}):
            self.assertFalse(self.cliente.get(config).json()["chave_configurada"])
            self.assertEqual(self.cliente.post(simulador, headers=MUTACAO,
                                               json={"mensagem": "Olá"}).status_code, 409)
            ajuste = {"modelo": "gpt-5-mini", "instrucoes": "Instrução de teste", "chave_api": chave}
            retorno = self.cliente.put(config, headers=MUTACAO, json=ajuste)
            self.assertEqual(retorno.status_code, 200, retorno.text)
            self.assertTrue(retorno.json()["chave_configurada"])
            self.assertNotIn(chave, retorno.text)
            with patch("atendimento_ia.sugerir_resposta", return_value={"resposta": "Exemplo", "transferir": False}) as sugerir:
                resposta = self.cliente.post(simulador, headers=MUTACAO, json={"mensagem": "Olá"})
                self.assertEqual(resposta.json()["resposta"], "Exemplo")
                self.assertEqual(sugerir.call_args.args[1], chave)
            self.assertEqual(self.cliente.put(config, headers=MUTACAO, json={"automatica": True}).status_code, 409)
            self._cadastrar_e_entrar("outra.ia")
            outra_conta = self.cliente.get(config).json()
            self.assertNotEqual(outra_conta["instrucoes"], ajuste["instrucoes"])
            self.assertFalse(outra_conta["chave_configurada"])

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

    def test_whatsapp_individual_isola_webhooks_historico_e_automacao(self):
        api = "/revisao/api"
        config = api + "/whatsapp/config"
        conversas = api + "/whatsapp/conversas"
        urls = []
        ids = []
        for numero in ("um", "dois"):
            self._cadastrar_e_entrar("conta." + numero)
            self.assertFalse(self.cliente.get(config).json()["configurados"]["access_token"])
            segredo = "segredo-para-teste-" + numero
            token = "verificacao-para-teste-123-" + numero
            dados = {"phone_number_id": "12345", "waba_id": "54321", "app_secret": segredo,
                     "verify_token": token, "access_token": "token-teste-" + numero}
            salvo = self.cliente.post(config, headers=MUTACAO, json=dados)
            self.assertEqual(salvo.status_code, 200, salvo.text)
            self.assertNotIn(segredo, salvo.text)
            mock_numero = SimpleNamespace(ok=True, json=lambda: {"data": [{"id": "12345"}]})
            mock_ativar = SimpleNamespace(ok=True, json=lambda: {"success": True})
            with patch("whatsapp_config.requests.get", return_value=mock_numero), \
                    patch("whatsapp_config.requests.post", return_value=mock_ativar) as meta_ativar:
                resposta = self.cliente.post(config + "/ativar-recebimento", headers=MUTACAO)
                self.assertEqual(resposta.status_code, 200, resposta.text)
                self.assertIs(resposta.json()["inscricao"], True)
                self.assertEqual(meta_ativar.call_args.kwargs["headers"]["Authorization"],
                                 "Bearer " + dados["access_token"])
                self.assertNotIn(dados["access_token"], resposta.text)
            url = "/revisao" + salvo.json()["webhook"]
            urls.append(url)
            desafio = {"hub.mode": "subscribe", "hub.verify_token": token, "hub.challenge": "123"}
            self.assertEqual(self.cliente.get(url, params=desafio).text, "123")
            self.assertEqual(self.cliente.get(conversas).json()["total"], 0)
            if ids:
                self.assertEqual(self.cliente.get(conversas + "/" + ids[0]).status_code, 404)
                self.assertEqual(self.cliente.patch(api + "/ia/conversas/" + ids[0], headers=MUTACAO,
                                                    json={"pausada": True}).status_code, 404)
            ia = {"chave_api": "sk-ficticia-conta-revisao-" + numero, "automatica": True}
            self.assertTrue(self.cliente.put(api + "/ia/config", headers=MUTACAO, json=ia).json()["automatica"])
            mensagem = {"from": "5581999990000", "id": "wamid.teste", "type": "text", "text": {"body": numero}}
            valor = {"metadata": {"phone_number_id": "12345"}, "messages": [mensagem]}
            corpo = json.dumps({"entry": [{"changes": [{"value": valor}]}]}).encode()
            assinatura = {"X-Hub-Signature-256": "sha256=" + hmac.digest(segredo.encode(), corpo, "sha256").hex()}
            with patch("atendimento_ia.sugerir_resposta", return_value={"transferir": False, "resposta": "Oi"}) as ia_mock, \
                    patch("whatsapp._post_meta", return_value=({}, "wamid.resposta")) as meta:
                self.assertEqual(self.cliente.post(url, content=corpo, headers=assinatura).status_code, 200)
                self.assertEqual(ia_mock.call_args.args[1], ia["chave_api"])
                self.assertEqual(meta.call_args.args[1]["access_token"], dados["access_token"])
                if ids:
                    self.assertEqual(self.cliente.post(urls[0], content=corpo, headers=assinatura).status_code, 403)
            lista = self.cliente.get(conversas).json()["conversas"]
            self.assertEqual(len(lista), 1)
            self.assertEqual([m["texto"] for m in lista[0]["mensagens"]], [numero, "Oi"])
            ids.append(lista[0]["id"])
        self.assertNotEqual(urls[0], urls[1])
        self.assertNotEqual(ids[0], ids[1])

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
