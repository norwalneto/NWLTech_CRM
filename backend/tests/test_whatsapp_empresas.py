import hmac
import json
import sys
import time
import unittest
from contextlib import ExitStack
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from fastapi.testclient import TestClient
from sqlalchemy import select

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from ambiente import EMAIL_ADMIN, MUTACAO, ORIGEM, SENHA_ADMIN, preparar_teste

APP_ID = "999000"
CONFIG_ID = "999001"
APP_SECRET = "segredo-simulado-cadastro-incorporado"
VERIFY_TOKEN = "verificacao-simulada-do-cadastro-incorporado"
CLIENTE = "5581999990000"
WABA_A, PHONE_A = "110001", "220001"
WABA_B, PHONE_B = "110002", "220002"
WABA_NAO_COEXISTENTE, PHONE_NAO_COEXISTENTE = "110007", "220007"
WABA_LEGADA, PHONE_LEGADA = "110009", "220009"
WABA_MULTI, PHONE_MULTI_A, PHONE_MULTI_B = "110012", "220012", "220013"
WABA_ADMIN, PHONE_ADMIN = "110018", "220018"
APP_SECRET_MANUAL = "segredo-simulado-do-canal-manual"
AUTORIZACOES = {
    "codigo-de-teste-empresa-a": (WABA_A, PHONE_A, "token-simulado-empresa-a"),
    "codigo-de-teste-empresa-b": (WABA_B, PHONE_B, "token-simulado-empresa-b"),
    "codigo-de-teste-sem-coexistencia": (WABA_NAO_COEXISTENTE, PHONE_NAO_COEXISTENTE, "token-simulado-sem-coexistencia"),
    "codigo-de-teste-multiplos": (WABA_MULTI, PHONE_MULTI_A, "token-simulado-multi"),
    "codigo-de-teste-admin": (WABA_ADMIN, PHONE_ADMIN, "token-simulado-admin-incorporado"),
    "codigo-de-teste-legado": (WABA_LEGADA, PHONE_LEGADA, "token-simulado-legado"),
}
ENDPOINT = "/api/whatsapp/incorporado"
WEBHOOK = "/api/webhooks/whatsapp/empresas"
SENHA = "senha-ficticia-empresa-para-testar"


def resposta(dados, status=200):
    return SimpleNamespace(status_code=status, ok=200 <= status < 300, json=lambda: dados)


def token_meta(token):
    return next((autorizacao for autorizacao in AUTORIZACOES.values() if autorizacao[2] == token), None)


class CadastroIncorporadoEmpresasTests(unittest.TestCase):
    def setUp(self):
        stack = ExitStack()
        self.addCleanup(stack.close)
        self.admin, self.store, self.app = preparar_teste(stack, {
            "WHATSAPP_EMBEDDED_APP_ID": APP_ID, "WHATSAPP_EMBEDDED_CONFIG_ID": CONFIG_ID,
            "WHATSAPP_EMBEDDED_APP_SECRET": APP_SECRET, "WHATSAPP_EMBEDDED_VERIFY_TOKEN": VERIFY_TOKEN,
            "WHATSAPP_WABA_ID": WABA_LEGADA, "WHATSAPP_PHONE_NUMBER_ID": PHONE_LEGADA,
            "WHATSAPP_ACCESS_TOKEN": "token-global-ficticio", "WHATSAPP_APP_SECRET": APP_SECRET_MANUAL,
            "OPENAI_API_KEY": "chave-administrativa-ficticia",
        })
        self.admin.headers.update(MUTACAO)
        login = self.admin.post("/api/auth/login", json={"email": EMAIL_ADMIN, "senha": SENHA_ADMIN})
        if login.status_code != 200:
            raise AssertionError(login.text)

    def _empresa(self, email):
        convite = self.admin.post("/api/empresas/convites", json={"email": email})
        self.assertEqual(convite.status_code, 201, convite.text)
        cliente = TestClient(self.app, base_url=ORIGEM, headers=MUTACAO)
        codigo = convite.json()["caminho"].split("#")[1]
        cadastro = cliente.post("/api/empresas/convites/aceitar", json={"convite": codigo, "senha": SENHA})
        self.assertEqual(cadastro.status_code, 201, cadastro.text)
        self.assertEqual(cadastro.json()["email"], email)
        repetido = cliente.post("/api/empresas/convites/aceitar", json={"convite": codigo, "senha": SENHA})
        self.assertEqual(repetido.status_code, 410, repetido.text)
        login = cliente.post("/api/auth/login", json={"email": email, "senha": SENHA})
        self.assertEqual(login.status_code, 200, login.text)
        self.assertEqual(login.json()["papel"], "empresa")
        self.assertFalse(login.json()["pode_buscar"])
        return cliente

    def _tentativa(self, empresa):
        retorno = empresa.post(ENDPOINT + "/iniciar")
        self.assertEqual(retorno.status_code, 200, retorno.text)
        self.assertEqual(retorno.json()["config_id"], CONFIG_ID)
        self.assertNotIn(APP_SECRET, retorno.text)
        return retorno.json()["tentativa"]

    def _meta(self, metodo, url, *, params=None, json=None, headers=None, **_):
        token = (headers or {}).get("Authorization", "").removeprefix("Bearer ")
        if url.endswith("/oauth/access_token"):
            self.assertEqual(metodo, "GET")
            self.assertEqual(params["client_secret"], APP_SECRET)
            autorizado = AUTORIZACOES.get(params["code"])
            return resposta({"access_token": autorizado[2]}) if autorizado else resposta({"error": {"code": 190}}, 400)
        if url.endswith("/debug_token"):
            self.assertEqual(token, f"{APP_ID}|{APP_SECRET}")
            waba_id, _, _ = token_meta(params["input_token"])
            return resposta({"data": {
                "app_id": APP_ID, "is_valid": True, "expires_at": int(time.time()) + 3600,
                "scopes": ["whatsapp_business_management", "whatsapp_business_messaging"],
                "granular_scopes": [
                    {"scope": "whatsapp_business_management", "target_ids": [waba_id]},
                    {"scope": "whatsapp_business_messaging", "target_ids": [waba_id]},
                ],
            }})
        waba_id, phone_id, _ = token_meta(token)
        if url.endswith(f"/{waba_id}/phone_numbers"):
            self.assertEqual(metodo, "GET")
            numeros = [phone_id, PHONE_MULTI_B] if waba_id == WABA_MULTI else [phone_id]
            return resposta({"data": [{
                "id": numero, "is_on_biz_app": waba_id != WABA_NAO_COEXISTENTE, "platform_type": "CLOUD_API",
                "display_phone_number": f"+55 {numero}", "verified_name": "Empresa simulada",
            } for numero in numeros]})
        if url.endswith(f"/{waba_id}/subscribed_apps"):
            self.assertEqual(metodo, "POST")
            self.assertEqual(json, {"override_callback_uri": ORIGEM + WEBHOOK, "verify_token": VERIFY_TOKEN})
            return resposta({"success": True})
        self.fail(f"Consulta inesperada à Meta no teste: {metodo} {url}")

    def _payload(self, waba_id, phone_id, texto, meta_id, campo="messages"):
        mensagem = {"id": meta_id, "timestamp": str(int(time.time())), "type": "text", "text": {"body": texto}}
        valor = {"metadata": {"phone_number_id": phone_id}}
        if campo == "messages":
            valor["messages"] = [{**mensagem, "from": CLIENTE}]
        else:
            valor["message_echoes"] = [{**mensagem, "to": CLIENTE}]
        return {"id": waba_id, "changes": [{"field": campo, "value": valor}]}

    def _entregar(self, entradas, assinatura_valida=True):
        corpo = json.dumps({"object": "whatsapp_business_account", "entry": entradas}).encode()
        assinatura = hmac.digest(APP_SECRET.encode(), corpo, "sha256").hex() if assinatura_valida else "invalida"
        return self.admin.post(WEBHOOK, content=corpo, headers={"X-Hub-Signature-256": "sha256=" + assinatura})

    def test_admin_conecta_com_o_mesmo_login_e_preserva_os_dois_canais(self):
        configuracao = self.admin.get("/api/whatsapp/config").json()
        self.assertTrue(configuracao["coexistencia"]["disponivel"])
        self.assertEqual(configuracao["canal_ativo"], "manual")
        self.assertEqual(configuracao["phone_number_id"], PHONE_LEGADA)
        materiais = "/api/ia/materiais"
        material = self.admin.post(materiais, headers={"X-CRM-File-Name": "empresa.md", "Content-Type": "application/octet-stream"},
                                   content=b"# Atendimento da empresa\nSegunda a sexta.")
        self.assertEqual(material.status_code, 201, material.text)
        sem_conexao = self.admin.post("/api/whatsapp/config/canal", json={"canal": "incorporado"})
        self.assertEqual(sem_conexao.status_code, 409, sem_conexao.text)
        corpo = json.dumps({"entry": [self._payload(WABA_LEGADA, PHONE_LEGADA, "Atendimento manual", "wamid.manual")]}).encode()
        assinatura = hmac.digest(APP_SECRET_MANUAL.encode(), corpo, "sha256").hex()
        recebido = self.admin.post("/webhook", content=corpo, headers={"X-Hub-Signature-256": "sha256=" + assinatura})
        self.assertEqual(recebido.status_code, 200, recebido.text)

        with patch("whatsapp_embedded.requests.request", side_effect=self._meta):
            cadastro = self.admin.post(ENDPOINT + "/concluir", json={
                "tentativa": self._tentativa(self.admin), "codigo": "codigo-de-teste-admin",
                "waba_id": WABA_ADMIN, "phone_number_id": PHONE_ADMIN,
            })
        self.assertEqual(cadastro.status_code, 200, cadastro.text)
        configuracao = self.admin.get("/api/whatsapp/config").json()
        self.assertEqual(configuracao["canal_ativo"], "incorporado")
        self.assertTrue(configuracao["coexistencia"]["conectado"])
        self.assertEqual(configuracao["phone_number_id"], PHONE_LEGADA)
        self.assertEqual(self.admin.get(materiais).json()["materiais"], [material.json()["material"]])

        entrada_admin = self._payload(WABA_ADMIN, PHONE_ADMIN, "Atendimento pela Meta", "wamid.admin")
        self.assertEqual(self._entregar([entrada_admin]).status_code, 200)
        novas = self.admin.get("/api/whatsapp/conversas").json()["conversas"]
        self.assertEqual([c["ultima_mensagem"] for c in novas], ["Atendimento pela Meta"])
        antigo = {"X-CRM-Canal-WhatsApp": "manual"}
        envio_atrasado = self.admin.post("/api/whatsapp/enviar", headers=antigo, json={
            "telefone": "+" + CLIENTE, "mensagem": "Oi",
        })
        self.assertEqual(envio_atrasado.status_code, 409, envio_atrasado.text)

        aba_atual = {"X-CRM-Canal-WhatsApp": "incorporado"}
        with patch("whatsapp.requests.post", return_value=resposta({"messages": [{"id": "wamid.admin.envio"}]})) as meta:
            envio = self.admin.post("/api/whatsapp/enviar", headers=aba_atual, json={
                "conversa_id": novas[0]["id"], "mensagem": "Recebido pela Meta",
            })
            self.assertEqual(envio.status_code, 200, envio.text)
            self.assertTrue(meta.call_args.args[0].endswith(f"/{PHONE_ADMIN}/messages"))
            self.assertEqual(meta.call_args.kwargs["headers"]["Authorization"], "Bearer token-simulado-admin-incorporado")

        retorno = self.admin.post("/api/whatsapp/config/canal", json={"canal": "manual"})
        self.assertEqual(retorno.json(), {"canal_ativo": "manual"})
        legadas = self.admin.get("/api/whatsapp/conversas").json()["conversas"]
        self.assertEqual([c["ultima_mensagem"] for c in legadas], ["Atendimento manual"])
        self.assertEqual(self.admin.get("/api/whatsapp/conversas/" + novas[0]["id"]).status_code, 404)
        self.assertEqual(self.admin.post("/api/whatsapp/config/canal", json={"canal": "incorporado"}).status_code, 200)
        self.assertEqual(self.admin.get("/api/whatsapp/conversas").json()["conversas"][0]["id"], novas[0]["id"])

    def test_conecta_duas_empresas_e_separa_mensagens_tokens_leads_e_modelos(self):
        empresa_a = self._empresa("empresa-a@example.com")
        empresa_b = self._empresa("empresa-b@example.com")
        self.assertEqual(empresa_a.post("/api/empresas/convites", json={"email": "outro@example.com"}).status_code, 403)
        self.assertEqual(empresa_a.post("/api/whatsapp/config", json={"phone_number_id": PHONE_LEGADA}).status_code, 403)
        self.assertEqual(empresa_a.post("/api/whatsapp/config/ativar-recebimento").status_code, 403)
        self.assertEqual(empresa_a.post("/api/whatsapp/config/canal", json={"canal": "manual"}).status_code, 403)
        self.assertFalse(empresa_a.get("/api/ia/config").json()["chave_configurada"])

        def dados(tentativa, codigo, waba, phone=None):
            return {"tentativa": tentativa, "codigo": codigo, "waba_id": waba, "phone_number_id": phone}

        autorizacao_a = dados(self._tentativa(empresa_a), "codigo-de-teste-empresa-a", WABA_A, PHONE_A)
        with patch("whatsapp_embedded.requests.request", side_effect=self._meta) as graph:
            self.assertEqual(empresa_b.post(ENDPOINT + "/concluir", json=autorizacao_a).status_code, 409)
            self.assertEqual(graph.call_count, 0)
            outra_sessao_a = TestClient(self.app, base_url=ORIGEM, headers=MUTACAO)
            self.assertEqual(outra_sessao_a.post("/api/auth/login", json={
                "email": "empresa-a@example.com", "senha": SENHA,
            }).status_code, 200)
            self.assertEqual(outra_sessao_a.post(ENDPOINT + "/concluir", json=autorizacao_a).status_code, 409)
            inicio_a = empresa_a.post(ENDPOINT + "/concluir", json=autorizacao_a)
            self.assertEqual(inicio_a.status_code, 200, inicio_a.text)
            self.assertEqual(empresa_a.post(ENDPOINT + "/concluir", json=autorizacao_a).status_code, 409)
            duplicada = dados(self._tentativa(empresa_b), "codigo-de-teste-empresa-a", WABA_A, PHONE_A)
            self.assertEqual(empresa_b.post(ENDPOINT + "/concluir", json=duplicada).status_code, 409)
            incorreto = dados(self._tentativa(empresa_b), "codigo-de-teste-empresa-b", WABA_A, PHONE_A)
            self.assertEqual(empresa_b.post(ENDPOINT + "/concluir", json=incorreto).status_code, 422)
            inicio_b = empresa_b.post(ENDPOINT + "/concluir", json=dados(
                self._tentativa(empresa_b), "codigo-de-teste-empresa-b", WABA_B,
            ))
            self.assertEqual(inicio_b.status_code, 200, inicio_b.text)

        from whatsapp_config import ConexaoMeta
        with self.store.sessoes()() as db:
            conexoes = db.scalars(select(ConexaoMeta)).all()
            self.assertEqual({canal.phone_number_id for canal in conexoes}, {PHONE_A, PHONE_B})
            for canal in conexoes:
                self.assertNotIn("token-simulado", canal.token_cifrado)

        self.assertEqual(self.admin.get(WEBHOOK, params={
            "hub.mode": "subscribe", "hub.verify_token": VERIFY_TOKEN, "hub.challenge": "1234",
        }).text, "1234")
        a = self._payload(WABA_A, PHONE_A, "Pedido da empresa A", "wamid.a")
        b = self._payload(WABA_B, PHONE_B, "Pedido da empresa B", "wamid.b")
        cruzado = self._payload(WABA_A, PHONE_B, "Evento com IDs divergentes", "wamid.cruzado")
        desconhecido = self._payload("990099", "990098", "Evento desconhecido", "wamid.desconhecido")
        eco = self._payload(WABA_A, PHONE_A, "Resposta enviada no celular A", "wamid.eco", "smb_message_echoes")
        self.assertEqual(self._entregar([a], assinatura_valida=False).status_code, 403)
        self.assertEqual(self._entregar([a, b, cruzado, desconhecido, eco, eco]).status_code, 200)

        conv_a, = empresa_a.get("/api/whatsapp/conversas").json()["conversas"]
        conv_b, = empresa_b.get("/api/whatsapp/conversas").json()["conversas"]
        self.assertNotEqual(conv_a["id"], conv_b["id"])
        self.assertEqual(conv_a["telefone"], conv_b["telefone"])
        self.assertEqual([(m["direcao"], m["texto"]) for m in conv_a["mensagens"]], [
            ("received", "Pedido da empresa A"), ("sent", "Resposta enviada no celular A"),
        ])
        self.assertEqual([m["texto"] for m in conv_b["mensagens"]], ["Pedido da empresa B"])
        self.assertEqual(empresa_b.get("/api/whatsapp/conversas/" + conv_a["id"]).status_code, 404)
        self.assertEqual(self.admin.get("/api/whatsapp/conversas").json()["conversas"], [])

        lead_a = empresa_a.post("/api/leads", json={"nome": "Lead A", "telefone": "+" + CLIENTE})
        lead_b = empresa_b.post("/api/leads", json={"nome": "Lead B", "telefone": "+" + CLIENTE})
        self.assertEqual(lead_a.status_code, 200, lead_a.text)
        self.assertEqual(lead_b.status_code, 200, lead_b.text)
        id_lead = lead_a.json()["leads"][0]["id"]
        self.assertEqual(empresa_b.delete("/api/leads/" + id_lead).status_code, 404)
        self.assertEqual([l["nome"] for l in empresa_b.get("/api/leads").json()["leads"]], ["Lead B"])

        for cliente, conversa, (waba_id, phone_id, token) in (
            (empresa_a, conv_a, AUTORIZACOES["codigo-de-teste-empresa-a"]),
            (empresa_b, conv_b, AUTORIZACOES["codigo-de-teste-empresa-b"]),
        ):
            config = cliente.get("/api/whatsapp/config")
            self.assertTrue(config.json()["conectado"])
            self.assertNotIn(token, config.text)
            with patch("whatsapp.requests.post", return_value=resposta({"messages": [{"id": "wamid.enviado"}]})) as meta:
                envio = cliente.post("/api/whatsapp/enviar", json={"conversa_id": conversa["id"], "mensagem": "Recebido"})
                self.assertEqual(envio.status_code, 200, envio.text)
                self.assertTrue(meta.call_args.args[0].endswith(f"/{phone_id}/messages"))
                self.assertEqual(meta.call_args.kwargs["headers"]["Authorization"], f"Bearer {token}")
            with patch("whatsapp.requests.get", return_value=resposta({"data": []})) as meta:
                lista = cliente.get("/api/whatsapp/templates")
                self.assertEqual(lista.status_code, 200, lista.text)
                self.assertTrue(meta.call_args.args[0].endswith(f"/{waba_id}/message_templates"))
                self.assertEqual(meta.call_args.kwargs["headers"]["Authorization"], f"Bearer {token}")

        lista_url = "/api/whatsapp/conversas"
        arquivo_a = f"{lista_url}/{conv_a['id']}/arquivamento"
        self.assertEqual(empresa_b.put(arquivo_a, json={"arquivada": True}).status_code, 404)
        self.assertEqual(empresa_a.put(arquivo_a, json={"arquivada": True}).status_code, 200)
        self.assertEqual(empresa_b.put(arquivo_a, json={"arquivada": False}).status_code, 404)
        self.assertEqual(empresa_b.get(lista_url, params={"estado": "arquivadas"}).json()["total"], 0)
        self.assertEqual(empresa_b.get(lista_url).json()["total"], 1)
        self.assertEqual(empresa_a.get(lista_url).json()["total"], 0)

        eco = self._payload(WABA_A, PHONE_A, "Enviado no celular", "wamid.arquivo.eco", "smb_message_echoes")
        nova_b = self._payload(WABA_B, PHONE_B, "Retorno no número B", "wamid.arquivo.b")
        self.assertEqual(self._entregar([eco, nova_b]).status_code, 200)
        self.assertEqual(empresa_a.get(lista_url, params={"estado": "arquivadas"}).json()["total"], 1)

        nova_a = self._payload(WABA_A, PHONE_A, "Retorno no número A", "wamid.arquivo.a")
        self.assertEqual(self._entregar([nova_a]).status_code, 200)
        ativa, = empresa_a.get(lista_url).json()["conversas"]
        self.assertEqual(ativa["id"], conv_a["id"])
        self.assertEqual([m["texto"] for m in ativa["mensagens"]], [
            "Pedido da empresa A", "Resposta enviada no celular A", "Recebido", "Enviado no celular", "Retorno no número A",
        ])

        rota_materiais = "/api/ia/materiais"
        cabecalhos = {"X-CRM-File-Name": "horarios.txt", "Content-Type": "application/octet-stream"}
        material_a = empresa_a.post(rota_materiais, headers=cabecalhos, content=b"Agenda: atendimento apenas na segunda.")
        material_b = empresa_b.post(rota_materiais, headers=cabecalhos, content=b"Agenda: atendimento apenas no domingo.")
        self.assertEqual(material_a.status_code, 201, material_a.text)
        self.assertEqual(material_b.status_code, 201, material_b.text)
        self.assertEqual(empresa_a.get(rota_materiais).json()["materiais"], [material_a.json()["material"]])
        self.assertEqual(empresa_b.get(rota_materiais).json()["materiais"], [material_b.json()["material"]])
        self.assertEqual(empresa_b.delete(f"{rota_materiais}/{material_a.json()['material']['id']}").status_code, 404)
        for cliente, dia, outro in ((empresa_a, "segunda", "domingo"), (empresa_b, "domingo", "segunda")):
            config = cliente.put("/api/ia/config", json={"chave_api": "sk-chave-empresa-ficticia-123456789"})
            self.assertEqual(config.status_code, 200, config.text)
            resultado = json.dumps({"resposta": "Posso consultar nossa agenda.", "transferir": False})
            saida = {"output": [{"type": "message", "content": [{"type": "output_text", "text": resultado}]}]}
            with patch("atendimento_ia.requests.post", return_value=resposta(saida)) as openai:
                teste = cliente.post("/api/ia/testar", json={"mensagem": "Como funciona a agenda?"})
                self.assertEqual(teste.status_code, 200, teste.text)
                contexto = json.loads(openai.call_args.kwargs["json"]["input"][-1]["content"])
                self.assertIn(dia, str(contexto["materiais_referencia"]))
                self.assertNotIn(outro, str(contexto["materiais_referencia"]))

    def test_recusa_waba_legada_e_numero_sem_coexistencia(self):
        empresa = self._empresa("empresa-c@example.com")
        with patch("whatsapp_embedded.requests.request", side_effect=self._meta) as graph:
            for codigo, status in [("codigo-de-teste-legado", 409), ("codigo-de-teste-sem-coexistencia", 422)]:
                waba, phone, _ = AUTORIZACOES[codigo]
                conexao = empresa.post(ENDPOINT + "/concluir", json={
                    "tentativa": self._tentativa(empresa), "codigo": codigo, "waba_id": waba, "phone_number_id": phone,
                })
                self.assertEqual(conexao.status_code, status, conexao.text)
            self.assertFalse(any(c.args[0] == "POST" for c in graph.call_args_list))
        self.assertFalse(empresa.get("/api/whatsapp/config").json()["vinculado"])

    def test_escolhe_um_dos_numeros_autorizados_com_a_mesma_sessao(self):
        empresa = self._empresa("empresa-multi@example.com")
        outra = self._empresa("empresa-outra@example.com")
        with patch("whatsapp_embedded.requests.request", side_effect=self._meta) as graph:
            retorno = empresa.post(ENDPOINT + "/concluir", json={
                "tentativa": self._tentativa(empresa), "codigo": "codigo-de-teste-multiplos", "waba_id": WABA_MULTI,
            })
            self.assertEqual(retorno.status_code, 200, retorno.text)
            self.assertEqual([n["id"] for n in retorno.json()["numeros"]], [PHONE_MULTI_A, PHONE_MULTI_B])
            self.assertNotIn("token-simulado-multi", retorno.text)
            self.assertFalse(empresa.get("/api/whatsapp/config").json()["vinculado"])
            escolha = {"tentativa": retorno.json()["tentativa_escolha"], "phone_number_id": PHONE_MULTI_B}
            sem_acesso = outra.post(ENDPOINT + "/selecionar-numero", json=escolha)
            self.assertEqual(sem_acesso.status_code, 409, sem_acesso.text)
            self.assertFalse(any(c.args[0] == "POST" for c in graph.call_args_list))
            resultado = empresa.post(ENDPOINT + "/selecionar-numero", json=escolha)
            self.assertEqual(resultado.status_code, 200, resultado.text)
            self.assertEqual(resultado.json()["telefone"], f"+55 {PHONE_MULTI_B}")
            replay = empresa.post(ENDPOINT + "/selecionar-numero", json=escolha)
            self.assertEqual(replay.status_code, 409, replay.text)


if __name__ == "__main__":
    unittest.main()
