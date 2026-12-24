import hmac
import json
import sys
import time
import unittest
from contextlib import ExitStack
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch
from urllib.parse import quote

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from ambiente import EMAIL_ADMIN, MUTACAO, ORIGEM, SENHA_ADMIN, preparar_teste


def resposta_http(status, dados):
    return SimpleNamespace(status_code=status, ok=200 <= status < 300, json=lambda: dados)


class AtendimentoCRMTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        stack = ExitStack()
        cls.addClassCleanup(stack.close)

        def legado(raiz):
            (raiz / "whatsapp_conversas.json").write_text(json.dumps([{
                "id": "5581888880001", "telefone": "81 88888-0001", "nome": "Contato anterior",
                "nao_lidas": 1,
                "mensagens": [{"direcao": "received", "texto": "Mensagem existente", "hora": "08:02"}],
            }]), encoding="utf-8")

        cls.client, cls.store, cls.app = preparar_teste(stack, {
            "WHATSAPP_APP_SECRET": "segredo-ficticio-da-meta",
            "WHATSAPP_VERIFY_TOKEN": "verificacao-de-teste",
            "WHATSAPP_ACCESS_TOKEN": "token-meta-ficticio", "WHATSAPP_PHONE_NUMBER_ID": "43210",
            "WHATSAPP_WABA_ID": "12345", "OPENAI_API_KEY": "",
        }, preparar_pasta=legado)
        resposta = cls.client.post("/api/auth/login", headers=MUTACAO, json={"email": EMAIL_ADMIN, "senha": SENHA_ADMIN})
        if resposta.status_code != 200:
            raise RuntimeError(resposta.text)
        cls.client.headers.update(MUTACAO)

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

    def test_arquiva_historico_e_reabre_com_mensagem_nova_ou_por_acao_manual(self):
        numero = "5581888880012"
        conversa_url = f"/api/whatsapp/conversas/{numero}"
        arquivo_url = f"{conversa_url}/arquivamento"
        lista_url = "/api/whatsapp/conversas"
        self.assertEqual(self.receber_texto(numero, "teste-arquivo-original", "Primeiro contato").status_code, 200)

        visitante = TestClient(self.app, base_url=ORIGEM, headers=MUTACAO)
        self.assertEqual(visitante.put(arquivo_url, json={"arquivada": True}).status_code, 401)
        self.assertEqual(self.client.put(arquivo_url, headers={"Origin": "https://outro.example.com"},
                                         json={"arquivada": True}).status_code, 403)
        arquivada = self.client.put(arquivo_url, json={"arquivada": True, "motivo": " Número de teste "})
        self.assertEqual(arquivada.status_code, 200, arquivada.text)
        guardada = arquivada.json()["conversa"]
        self.assertTrue(guardada["arquivada"])
        self.assertEqual(guardada["motivo_arquivamento"], "Número de teste")
        self.assertEqual([m["texto"] for m in guardada["mensagens"]], ["Primeiro contato"])
        repetida = self.client.put(arquivo_url, json={"arquivada": True}).json()["conversa"]
        self.assertEqual(repetida["motivo_arquivamento"], guardada["motivo_arquivamento"])
        self.assertNotIn(numero, [c["id"] for c in self.client.get(lista_url).json()["conversas"]])
        resumo, = self.client.get(lista_url, params={"estado": "arquivadas", "resumo": True}).json()["conversas"]
        self.assertEqual(resumo["id"], numero)
        self.assertNotIn("mensagens", resumo)

        msg = {"from": numero, "id": "teste-arquivo-atrasado", "type": "text", "text": {"body": "Mensagem atrasada"},
               "timestamp": str(guardada["arquivada_em"] - 120)}
        self.assertEqual(self.webhook({"messages": [msg]}).status_code, 200)
        self.assertEqual(self.receber_texto(numero, "teste-arquivo-original").status_code, 200)
        self.assertEqual(self.webhook({"statuses": [{"id": "teste-arquivo-entrega", "status": "read"}]}).status_code, 200)
        self.assertTrue(self.client.get(conversa_url).json()["conversa"]["arquivada"])

        self.assertEqual(self.receber_texto(numero, "teste-arquivo-novo", "Retomando conversa").status_code, 200)
        reaberta = self.client.get(conversa_url).json()["conversa"]
        self.assertFalse(reaberta["arquivada"])
        self.assertEqual(reaberta["id"], numero)
        self.assertEqual([m["texto"] for m in reaberta["mensagens"]],
                         ["Mensagem atrasada", "Primeiro contato", "Retomando conversa"])
        self.assertEqual(self.client.get(lista_url, params={"estado": "arquivadas"}).json()["total"], 0)

        self.assertTrue(self.client.put(arquivo_url, json={"arquivada": True}).json()["conversa"]["arquivada"])
        manual = self.client.put(arquivo_url, json={"arquivada": False}).json()["conversa"]
        self.assertFalse(manual["arquivada"])
        self.assertEqual(manual["mensagens"], reaberta["mensagens"])
        with self.store.sessoes()() as db:
            ciclos = db.query(self.store.ArquivoConversa).filter_by(conversa_id=numero).all()
            self.assertEqual(len(ciclos), 2)
            self.assertTrue(all(ciclo.vigente is None and ciclo.reaberta_em for ciclo in ciclos))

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

    def test_celular_br_preserva_numero_autorizado_e_conversa(self):
        completo, wa_id = "5581977770005", "558177770005"
        resposta_meta = resposta_http(200, {"messages": [{"id": "br-envio"}], "contacts": [{"wa_id": wa_id}]})
        with patch("whatsapp.requests.post", return_value=resposta_meta) as meta:
            envio = self.client.post("/api/whatsapp/enviar-template", json={"telefone": "+" + completo})
        self.assertEqual(envio.status_code, 200, envio.text)
        self.assertEqual(meta.call_args.kwargs["json"]["to"], completo)
        conversa_id = envio.json()["conversa"]["id"]
        self.assertEqual(envio.json()["conversa"]["telefone"], completo)
        self.assertEqual(self.receber_texto(wa_id, "br-recebido", "Oi").status_code, 200)
        with patch("whatsapp.requests.post", return_value=resposta_http(200, {"messages": [{"id": "br-resposta"}], "contacts": [{"wa_id": wa_id}]})) as meta:
            resposta = self.client.post("/api/whatsapp/enviar", json={"conversa_id": conversa_id, "mensagem": "Olá"})
        self.assertEqual(resposta.status_code, 200, resposta.text)
        self.assertEqual(meta.call_args.kwargs["json"]["to"], completo)
        self.assertEqual(resposta.json()["conversa"]["telefone"], completo)
        self.assertEqual(len(resposta.json()["conversa"]["mensagens"]), 3)
        self.assertEqual(sum(c["telefone"] in (completo, wa_id) for c in self.client.get("/api/whatsapp/conversas").json()["conversas"]), 1)

    def test_conversa_antiga_recupera_numero_do_lead_e_mantem_historico(self):
        completo, wa_id = "5581977770006", "558177770006"
        self.assertEqual(self.receber_texto(wa_id, "br-antigo", "Mensagem anterior").status_code, 200)
        with patch("whatsapp.listar_leads", return_value=[{"telefone": "+55 (81) 97777-0006"}]), \
                patch("whatsapp.requests.post", return_value=resposta_http(200, {"messages": [{"id": "br-corrigido"}], "contacts": [{"wa_id": wa_id}]})) as meta:
            resposta = self.client.post("/api/whatsapp/enviar", json={"conversa_id": wa_id, "mensagem": "Resposta"})
        self.assertEqual(resposta.status_code, 200, resposta.text)
        self.assertEqual(meta.call_args.kwargs["json"]["to"], completo)
        conversa = resposta.json()["conversa"]
        self.assertEqual(conversa["id"], wa_id)
        self.assertEqual(conversa["telefone"], completo)
        self.assertEqual([m["texto"] for m in conversa["mensagens"]], ["Mensagem anterior", "Resposta"])
        self.assertEqual(self.receber_texto(wa_id, "br-antigo-2").status_code, 200)
        self.assertEqual(self.client.get(f"/api/whatsapp/conversas/{wa_id}").json()["conversa"]["telefone"], completo)
        self.assertEqual(self.store.variante_celular_br("558132210001"), "")
        self.assertEqual(self.store.variante_celular_br("15551234567"), "")

    def test_modelo_criado_retorna_status_real_e_dados_para_catalogo(self):
        criado = resposta_http(200, {"id": "123456", "status": "PENDING", "category": "UTILITY"})
        with patch("whatsapp.requests.post", return_value=criado) as meta:
            r = self.client.post("/api/whatsapp/criar-template", json={
                "nome": "service_update", "categoria": "UTILITY", "idioma": "en_US", "corpo": "Your service is ready."
            })
        self.assertEqual(r.status_code, 200, r.text)
        self.assertEqual(r.json()["template"], {"id": "123456", "name": "service_update", "language": "en_US",
                         "category": "UTILITY", "status": "PENDING", "corpo": "Your service is ready."})
        self.assertTrue(meta.call_args.args[0].endswith("/12345/message_templates"))
        self.assertNotIn("token-meta-ficticio", r.text)

    def test_catalogo_modelos_lista_pendentes_e_aprovados_com_paginacao(self):
        pendente = {"id": "1", "name": "pendente", "language": "en_US", "category": "UTILITY", "status": "PENDING",
                    "components": [{"type": "BODY", "text": "Aguardando avaliação"}]}
        aprovado = {"id": "2", "name": "aprovado", "language": "pt_BR", "category": "MARKETING", "status": "APPROVED",
                    "components": [{"type": "BODY", "text": "Modelo aprovado"}]}
        paginas = [resposta_http(200, {"data": [pendente], "paging": {"next": "https://example.invalid/ignorado", "cursors": {"after": "cursor1"}}}),
                   resposta_http(200, {"data": [aprovado]})]
        with patch("whatsapp.requests.get", side_effect=paginas) as meta:
            r = self.client.get("/api/whatsapp/templates")
        self.assertEqual(r.status_code, 200, r.text)
        self.assertEqual([m["status"] for m in r.json()["templates"]], ["PENDING", "APPROVED"])
        self.assertEqual(len(r.json()["aprovados"]), 1)
        self.assertEqual(r.json()["templates"][0]["corpo"], "Aguardando avaliação")
        self.assertTrue(r.json()["completa"])
        self.assertEqual(meta.call_args_list[1].kwargs["params"]["after"], "cursor1")
        self.assertTrue(meta.call_args_list[1].args[0].endswith("/12345/message_templates"))
        with patch("whatsapp.requests.get", side_effect=paginas):
            r = self.client.get("/api/whatsapp/templates?apenas_aprovados=true")
        self.assertEqual([m["name"] for m in r.json()["templates"]], ["aprovado"])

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
        with TestClient(self.app, base_url=ORIGEM) as anonimo:
            self.assertEqual(anonimo.get("/api/ia/config").status_code, 401)
        chave_ficticia = "sk-proj-chave-ficticia-123456789"
        configuracao = {"chave_api": chave_ficticia, "automatica": True, "conhecimento": "A NWL Tech cria sites."}
        salvo = self.client.put("/api/ia/config", json=configuracao)
        self.assertEqual(salvo.status_code, 200)
        self.assertTrue(salvo.json()["automatica"])
        self.assertNotIn(chave_ficticia, salvo.text)
        self.assertNotIn(chave_ficticia, json.dumps(self.store.ler_preferencia("openai_atendimento")))
        arquivo = self.client.post("/api/ia/materiais", headers={
            "X-CRM-File-Name": "servicos.md", "Content-Type": "application/octet-stream",
        }, content=b"# Site\nO site inclui pagina de contato.")
        self.assertEqual(arquivo.status_code, 201, arquivo.text)
        arquivo_id = arquivo.json()["material"]["id"]
        self.addCleanup(self.client.delete, f"/api/ia/materiais/{arquivo_id}")

        saida = {"output": [{"type": "message", "content": [{
            "type": "output_text", "text": json.dumps({"resposta": "Qual é a área da sua empresa?", "transferir": False})
        }]}]}
        chamadas = []

        def post_simulado(url, **kwargs):
            chamadas.append(url)
            if url == "https://api.openai.com/v1/responses":
                self.assertFalse(kwargs["json"]["store"])
                self.assertIn("A NWL Tech cria sites", kwargs["json"]["instructions"])
                conteudo = json.loads(kwargs["json"]["input"][-1]["content"])
                self.assertEqual(conteudo["materiais_referencia"][0]["arquivo"], "servicos.md")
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
        self.client.put("/api/ia/config", json={"automatica": False, "remover_chave": True})

    def test_materiais_ia_consultam_trechos_relevantes_e_permitem_remocao(self):
        rota = "/api/ia/materiais"

        def enviar(nome, dados):
            return self.client.post(rota, headers={"X-CRM-File-Name": quote(nome, safe=""),
                                                 "Content-Type": "application/octet-stream"}, content=dados)

        with TestClient(self.app, base_url=ORIGEM, headers=MUTACAO) as visitante:
            self.assertEqual(visitante.get(rota).status_code, 401)
        self.assertEqual(enviar("../servicos.md", b"Site").status_code, 422)
        self.assertEqual(enviar("catalogo.pdf", b"Conteudo").status_code, 422)
        self.assertEqual(enviar("vazio.txt", b" \r\n").status_code, 422)
        self.assertEqual(enviar("binario.md", b"\x00\x01\x00").status_code, 422)
        self.assertEqual(enviar("grande.txt", b"A" * (128 * 1024 + 1)).status_code, 413)

        site = enviar("Catálogo.md", "# Site institucional\nPreço a partir de R$ 1.200.\n\n# Contrato\nRevisão anual.".encode())
        foto = enviar("Fotos.txt", "Preços dos ensaios de fotografia corporativa sob consulta.".encode("utf-16"))
        self.assertEqual(site.status_code, 201, site.text)
        self.assertEqual(foto.status_code, 201, foto.text)
        self.assertEqual(enviar("catálogo.MD", b"Site").status_code, 409)
        materiais = self.client.get(rota).json()["materiais"]
        self.assertEqual({m["nome"] for m in materiais}, {"Catálogo.md", "Fotos.txt"})
        self.assertTrue(all("texto" not in m for m in materiais))
        self.assertEqual(self.client.put("/api/ia/config", json={"chave_api": "sk-chave-teste-materiais-123456789"}).status_code, 200)

        conteudo = {"resposta": "O site começa em R$ 1.200.", "transferir": False}
        saida = {"output": [{"type": "message", "content": [{"type": "output_text", "text": json.dumps(conteudo)}]}]}
        pergunta = "Qual é o valor do site institucional?"
        simulador = "/api/ia/testar"
        numero = "5581888880014"
        self.assertEqual(self.receber_texto(numero, "teste-docs-entrada", pergunta).status_code, 200)
        with patch("atendimento_ia.requests.post", return_value=resposta_http(200, saida)) as modelo:
            for url, entrada in ((simulador, {"mensagem": pergunta}), (f"/api/ia/conversas/{numero}/sugerir", {})):
                retorno = self.client.post(url, json=entrada)
                self.assertEqual(retorno.status_code, 200, retorno.text)
                self.assertEqual(retorno.json()["materiais_consultados"], ["Catálogo.md"])
                requisicao = modelo.call_args.kwargs["json"]
                self.assertNotIn("R$ 1.200", requisicao["instructions"])
                contexto = json.loads(requisicao["input"][-1]["content"])
                self.assertEqual(contexto["mensagem_cliente"], pergunta)
                trechos, = contexto["materiais_referencia"]
                self.assertIn("R$ 1.200", trechos["trecho"])
                self.assertNotIn("Revisão anual", trechos["trecho"])
                self.assertNotIn("fotografia", str(contexto))

            self.assertEqual(self.client.delete(f"{rota}/{site.json()['material']['id']}").status_code, 200)
            retorno = self.client.post(simulador, json={"mensagem": "Vocês fazem ensaios de fotografia?"})
            self.assertEqual(retorno.json()["materiais_consultados"], ["Fotos.txt"])
            self.assertEqual(self.client.delete(f"{rota}/{foto.json()['material']['id']}").status_code, 200)
            retorno = self.client.post(simulador, json={"mensagem": pergunta})
            self.assertEqual(retorno.json()["materiais_consultados"], [])
            self.assertEqual(modelo.call_args.kwargs["json"]["input"][-1]["content"], pergunta)
        self.client.put("/api/ia/config", json={"remover_chave": True})


if __name__ == "__main__":
    unittest.main()
