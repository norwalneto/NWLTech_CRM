import hmac
import json
import os
import sys
import tempfile
import time
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))


def resposta_http(status, dados):
    return SimpleNamespace(status_code=status, ok=200 <= status < 300, json=lambda: dados)


class AtendimentoCRMTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.pasta = tempfile.TemporaryDirectory()
        cls.addClassCleanup(cls.pasta.cleanup)
        raiz = Path(cls.pasta.name)
        (raiz / "whatsapp_conversas.json").write_text(json.dumps([{
            "id": "5581888880001", "telefone": "81 88888-0001", "nome": "Contato anterior",
            "nao_lidas": 1,
            "mensagens": [{"direcao": "received", "texto": "Mensagem existente", "hora": "08:02"}],
        }]), encoding="utf-8")
        ambiente = patch.dict(os.environ, {
            "PORT": "8000", "CRM_DATA_DIR": str(raiz),
            "DATABASE_URL": f"sqlite:///{raiz / 'teste.sqlite3'}",
            "WHATSAPP_APP_SECRET": "segredo-ficticio-da-meta",
            "WHATSAPP_VERIFY_TOKEN": "verificacao-de-teste",
            "WHATSAPP_ACCESS_TOKEN": "token-meta-ficticio", "WHATSAPP_PHONE_NUMBER_ID": "43210",
            "WHATSAPP_WABA_ID": "12345",
            "CRM_ADMIN_TOKEN": "senha-ficticia-de-administracao", "OPENAI_API_KEY": "",
        })
        ambiente.start()
        cls.addClassCleanup(ambiente.stop)
        with patch("dotenv.load_dotenv", return_value=False):
            import main
            import chat_store
        cls.store = chat_store
        cls.client = TestClient(main.app)
        cls.addClassCleanup(cls.client.close)
        cls.admin = {"Authorization": "Bearer senha-ficticia-de-administracao"}

    def webhook(self, valor, *, valido=True):
        valor.setdefault("metadata", {"phone_number_id": "43210"})
        corpo = json.dumps({"entry": [{"changes": [{"field": "messages", "value": valor}]}]}).encode()
        assinatura = hmac.digest(b"segredo-ficticio-da-meta", corpo, "sha256").hex() if valido else "invalid"
        return self.client.post("/webhook", content=corpo, headers={"X-Hub-Signature-256": "sha256=" + assinatura})

    def receber_texto(self, numero, identificador, texto="Quero um site"):
        return self.webhook({"messages": [{
            "from": numero, "id": identificador, "timestamp": str(int(time.time())),
            "type": "text", "text": {"body": texto},
        }]})

    def test_resposta_real_no_historico_sem_duplicar_e_marcacao_de_leitura(self):
        numero = "5581888880002"
        desafio = self.client.get("/api/webhook/whatsapp", params={
            "hub.mode": "subscribe", "hub.verify_token": "verificacao-de-teste", "hub.challenge": "abc"
        })
        self.assertEqual(desafio.text, "abc")
        self.assertEqual(self.webhook({"messages": []}, valido=False).status_code, 403)
        self.assertEqual(self.receber_texto(numero, "msg-recebida").status_code, 200)
        self.assertEqual(self.receber_texto(numero, "msg-recebida").status_code, 200)
        conversa = self.client.get(f"/api/whatsapp/conversas/{numero}").json()["conversa"]
        self.assertEqual(conversa["nao_lidas"], 1)
        self.assertTrue(conversa["janela_24h"])
        self.assertEqual([m["texto"] for m in conversa["mensagens"]], ["Quero um site"])
        self.client.post(f"/api/whatsapp/conversas/{numero}/ler", json={"mensagem_id": conversa["ultimo_id"]})
        resumo = self.client.get("/api/whatsapp/conversas?resumo=true").json()["conversas"]
        encontrado = next(c for c in resumo if c["id"] == numero)
        self.assertEqual(encontrado["nao_lidas"], 0)
        self.assertNotIn("mensagens", encontrado)

    def test_historico_legado_permanece_e_nao_duplica(self):
        url = "/api/whatsapp/conversas/5581888880001"
        for _ in range(2):
            conversa = self.client.get(url).json()["conversa"]
            self.assertEqual(conversa["nome"], "Contato anterior")
            self.assertEqual([m["texto"] for m in conversa["mensagens"]], ["Mensagem existente"])
            self.assertEqual(conversa["nao_lidas"], 1)

    def test_envio_recusado_e_status_fora_de_ordem(self):
        telefone = "81 88888-0003"
        numero = "5581888880003"
        with patch("whatsapp.requests.post", return_value=resposta_http(400, {"error": {"message": "recusado"}})):
            falha = self.client.post("/api/whatsapp/enviar", json={"telefone": telefone, "mensagem": "Oi"})
        self.assertEqual(falha.status_code, 400)
        self.assertEqual(self.client.get(f"/api/whatsapp/conversas/{numero}").status_code, 404)

        self.assertEqual(self.webhook({"statuses": [{"id": "meta-out", "status": "read"}]}).status_code, 200)
        sucesso = resposta_http(200, {"messages": [{"id": "meta-out"}], "contacts": [{"wa_id": numero}]})
        with patch("whatsapp.requests.post", return_value=sucesso) as meta:
            envio = self.client.post("/api/whatsapp/enviar", json={"telefone": telefone, "mensagem": "Oi real"})
        self.assertEqual(meta.call_args.kwargs["json"]["to"], numero)
        self.assertEqual(envio.json()["conversa"]["mensagens"][0]["status"], "read")
        self.webhook({"statuses": [{"id": "meta-out", "status": "delivered"}]})
        conversa = self.client.get(f"/api/whatsapp/conversas/{numero}").json()["conversa"]
        self.assertEqual(len(conversa["mensagens"]), 1)
        self.assertEqual(conversa["mensagens"][0]["status"], "read")

    def test_contato_sem_numero_visivel_pode_receber_resposta(self):
        bsuid = "BR.123456789"
        self.assertEqual(self.webhook({"messages": [{
            "id": "msg-bsuid", "from_user_id": bsuid, "type": "text", "text": {"body": "Olá"}
        }]}).status_code, 200)
        with patch("whatsapp.requests.post", return_value=resposta_http(200, {"messages": [{"id": "out-bsuid"}]})) as meta:
            resposta = self.client.post("/api/whatsapp/enviar", json={"conversa_id": bsuid, "mensagem": "Oi"})
        self.assertEqual(resposta.status_code, 200)
        self.assertEqual(meta.call_args.kwargs["json"]["recipient"], bsuid)

    def test_ia_protegida_chave_criptografada_e_automacao_idempotente(self):
        self.assertEqual(self.client.get("/api/ia/config").status_code, 401)
        chave_ficticia = "sk-proj-chave-ficticia-123456789"
        configuracao = {"chave_api": chave_ficticia, "automatica": True, "conhecimento": "A NWL Tech cria sites."}
        salvo = self.client.put("/api/ia/config", json=configuracao, headers=self.admin)
        self.assertEqual(salvo.status_code, 200)
        self.assertTrue(salvo.json()["automatica"])
        self.assertNotIn(chave_ficticia, salvo.text)
        self.assertNotIn(chave_ficticia, json.dumps(self.store.ler_preferencia("openai_atendimento")))

        saida = {"output": [{"type": "message", "content": [{
            "type": "output_text", "text": json.dumps({"resposta": "Qual é a área da sua empresa?", "transferir": False})
        }]}]}
        chamadas = []

        def post_simulado(url, **kwargs):
            chamadas.append(url)
            if url == "https://api.openai.com/v1/responses":
                self.assertFalse(kwargs["json"]["store"])
                self.assertIn("A NWL Tech cria sites", kwargs["json"]["instructions"])
                return resposta_http(200, saida)
            self.assertEqual(kwargs["json"]["text"]["body"], "Qual é a área da sua empresa?")
            return resposta_http(200, {"messages": [{"id": "out-ia"}]})

        numero = "5581888880004"
        with patch("requests.post", side_effect=post_simulado):
            self.assertEqual(self.receber_texto(numero, "ia-in").status_code, 200)
            self.assertEqual(self.receber_texto(numero, "ia-in").status_code, 200)
        self.assertEqual(len(chamadas), 2)
        conversa = self.client.get(f"/api/whatsapp/conversas/{numero}").json()["conversa"]
        self.assertEqual([m["direcao"] for m in conversa["mensagens"]], ["received", "sent"])
        self.client.put("/api/ia/config", json={"automatica": False, "remover_chave": True}, headers=self.admin)


if __name__ == "__main__":
    unittest.main()
