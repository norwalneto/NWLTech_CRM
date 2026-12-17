import hmac
import json
import logging
import os
import re
import time
from typing import Optional

import requests
from fastapi import APIRouter, BackgroundTasks, HTTPException, Query, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import PlainTextResponse
from pydantic import BaseModel, Field

import atendimento_ia
import chat_store
from database import BASE_DIR

router = APIRouter()
logger = logging.getLogger(__name__)
CONFIG_PATH = BASE_DIR / "whatsapp_config.json"
TIPOS_RECEBIDOS = {
    "image": "Imagem", "audio": "Áudio", "video": "Vídeo", "document": "Documento",
    "sticker": "Figurinha", "location": "Localização", "contacts": "Contato",
    "reaction": "Reação", "unsupported": "Mensagem não suportada",
}


class DestinoWhatsApp(BaseModel):
    telefone: str = Field(default="", max_length=60)
    conversa_id: str | None = Field(default=None, max_length=128)
    nome_contato: str = Field(default="", max_length=255)


class EnviarMensagemWhatsAppRequest(DestinoWhatsApp):
    mensagem: str = Field(min_length=1, max_length=4096)


class EnviarTemplateWhatsAppRequest(DestinoWhatsApp):
    template_nome: str = Field(default="hello_world", max_length=512)
    idioma: str = Field(default="pt_BR", max_length=16)


class CriarTemplateWhatsAppRequest(BaseModel):
    nome: str
    categoria: str = "MARKETING"
    idioma: str = "pt_BR"
    corpo: str


class ConfigWhatsAppRequest(BaseModel):
    verify_token: str | None = None
    phone_number_id: str | None = None
    waba_id: str | None = None
    access_token: str | None = None


class LeituraRequest(BaseModel):
    mensagem_id: int = Field(gt=0)


def _config_local():
    try:
        dados = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
        return dados if isinstance(dados, dict) else {}
    except (OSError, ValueError):
        return {}


def carregar_config_meta():
    dados = {**_config_local(), **chat_store.ler_preferencia("whatsapp_meta")}
    return {
        "verify_token": (os.getenv("WHATSAPP_VERIFY_TOKEN") or dados.get("verify_token") or "nwltech_verify_token").strip(),
        "phone_number_id": (os.getenv("WHATSAPP_PHONE_NUMBER_ID") or dados.get("phone_number_id") or "").strip(),
        "waba_id": (os.getenv("WHATSAPP_WABA_ID") or dados.get("waba_id") or "").strip(),
        "access_token": (os.getenv("WHATSAPP_ACCESS_TOKEN") or dados.get("access_token") or "").strip(),
    }


def _config_publica():
    cfg = carregar_config_meta()
    return {"sucesso": True, "verify_token_configurado": bool(cfg["verify_token"]),
            "phone_number_id": cfg["phone_number_id"], "waba_id": cfg["waba_id"],
            "access_token_configurado": bool(cfg["access_token"])}


@router.get("/api/whatsapp/config")
def obter_config_whatsapp():
    return _config_publica()


@router.post("/api/whatsapp/config")
def salvar_config_whatsapp(req: ConfigWhatsAppRequest, request: Request):
    if os.getenv("CRM_ADMIN_TOKEN", "").strip():
        atendimento_ia.autorizar_admin(request.headers.get("authorization", ""))
    atual = {**_config_local(), **chat_store.ler_preferencia("whatsapp_meta")}
    atual.update({chave: valor.strip() for chave, valor in req.model_dump(exclude_none=True).items() if valor.strip()})
    chat_store.salvar_preferencia("whatsapp_meta", atual)
    return _config_publica()


@router.get("/api/whatsapp/conversas")
def listar_conversas_whatsapp(resumo: bool = False):
    conversas = chat_store.listar_conversas(resumo=resumo)
    return {"sucesso": True, "total": len(conversas), "conversas": conversas}


@router.get("/api/whatsapp/conversas/{conversa_id}")
def detalhar_conversa(conversa_id: str):
    conversa = chat_store.obter_conversa(conversa_id)
    if conversa is None:
        raise HTTPException(404, "Conversa não encontrada.")
    return {"sucesso": True, "conversa": conversa}


@router.post("/api/whatsapp/conversas/{conversa_id}/ler")
def marcar_lida(conversa_id: str, req: LeituraRequest):
    chat_store.marcar_como_lida(conversa_id, req.mensagem_id)
    return {"sucesso": True}


def _post_meta(pedido: dict, cfg: dict):
    versao = os.getenv("WHATSAPP_GRAPH_API_VERSION", "v21.0")
    url = f"https://graph.facebook.com/{versao}/{cfg['phone_number_id']}/messages"
    try:
        resp = requests.post(url, json=pedido, headers={"Authorization": f"Bearer {cfg['access_token']}"},
                             timeout=(5, 15))
        dados = resp.json()
    except (requests.RequestException, ValueError) as exc:
        raise HTTPException(502, "Conexão com a Meta interrompida. Confira a conversa antes de tentar novamente.") from exc
    if not resp.ok:
        erro = dados.get("error") or {}
        if erro.get("code") == 190:
            raise HTTPException(400, "A Meta recusou o token do WhatsApp. Confira a configuração do backend.")
        if erro.get("code") == 131047:
            raise HTTPException(400, "A janela de 24 horas expirou. Use um modelo aprovado para iniciar a conversa.")
        raise HTTPException(400, f"Erro da Meta: {erro.get('message') or 'envio recusado'}")
    mensagens = dados.get("messages") or []
    meta_id = mensagens[0].get("id") if mensagens else None
    if not meta_id:
        raise HTTPException(502, "A Meta não confirmou o envio da mensagem.")
    return dados, meta_id


def _enviar(destino: DestinoWhatsApp, conteudo: dict, texto: str):
    cfg = carregar_config_meta()
    if not cfg["access_token"] or not cfg["phone_number_id"]:
        raise HTTPException(400, "Configure o token e o ID do número do WhatsApp no backend.")

    conversa = chat_store.obter_conversa(destino.conversa_id) if destino.conversa_id else None
    telefone = (conversa or {}).get("telefone") or chat_store.telefone_internacional(destino.telefone)
    bsuid = (conversa or {}).get("bsuid", "")
    if not telefone and not bsuid:
        raise HTTPException(422, "Selecione um contato ou digite um telefone com DDD.")
    para = {"to": telefone} if telefone else {"recipient": bsuid}
    dados, meta_id = _post_meta({
        "messaging_product": "whatsapp", "recipient_type": "individual", **para, **conteudo,
    }, cfg)

    contatos = dados.get("contacts") or []
    confirmado = contatos[0] if contatos else {}
    telefone = confirmado.get("wa_id") or telefone
    bsuid = confirmado.get("user_id") or bsuid
    conversa_id, _, _ = chat_store.registrar_mensagem(
        telefone=telefone, bsuid=bsuid, conversa_id=destino.conversa_id,
        nome=destino.nome_contato.strip(), texto=texto, tipo=conteudo["type"], direcao="sent", meta_id=meta_id,
    )
    return {"sucesso": True, "resposta_meta": dados, "conversa": chat_store.obter_conversa(conversa_id)}


@router.post("/api/whatsapp/enviar")
def enviar_mensagem_whatsapp(req: EnviarMensagemWhatsAppRequest):
    texto = req.mensagem.strip()
    if not texto:
        raise HTTPException(422, "Digite uma mensagem.")
    return _enviar(req, {"type": "text", "text": {"body": texto, "preview_url": True}}, texto)


@router.post("/api/whatsapp/enviar-template")
def enviar_template_whatsapp(req: EnviarTemplateWhatsAppRequest):
    nome = req.template_nome.strip()
    idioma = req.idioma.strip()
    if not re.fullmatch(r"[a-z0-9_]+", nome) or not idioma:
        raise HTTPException(422, "Selecione um modelo válido.")
    return _enviar(req, {
        "type": "template", "template": {"name": nome, "language": {"code": idioma}},
    }, f"Modelo: {nome} · {idioma}")


def _validar_webhook(hub_mode, hub_verify_token, hub_challenge):
    esperado = carregar_config_meta()["verify_token"]
    if hub_mode == "subscribe" and hmac.compare_digest((hub_verify_token or "").encode(), esperado.encode()):
        return PlainTextResponse(hub_challenge or "")
    raise HTTPException(403, "Token de verificação do webhook inválido.")


@router.get("/webhook")
@router.get("/api/webhook/whatsapp")
def verificar_webhook(
    hub_mode: Optional[str] = Query(None, alias="hub.mode"),
    hub_verify_token: Optional[str] = Query(None, alias="hub.verify_token"),
    hub_challenge: Optional[str] = Query(None, alias="hub.challenge"),
):
    return _validar_webhook(hub_mode, hub_verify_token, hub_challenge)


def _texto_recebido(msg: dict, tipo: str):
    if tipo == "text":
        return (msg.get("text") or {}).get("body", "")
    if tipo == "button":
        return (msg.get("button") or {}).get("text") or "Resposta de botão"
    if tipo == "interactive":
        escolha = msg.get("interactive") or {}
        return ((escolha.get("button_reply") or {}).get("title")
                or (escolha.get("list_reply") or {}).get("title") or "Resposta interativa")
    rotulo = TIPOS_RECEBIDOS.get(tipo, "Mensagem")
    legenda = (msg.get(tipo) or {}).get("caption") if tipo in ("image", "video", "document") else None
    return f"{rotulo} · {legenda}" if legenda else rotulo


def _processar_payload(payload: dict, assinado: bool):
    cfg = carregar_config_meta()
    recebidas = []
    for entry in payload.get("entry", []):
        for change in entry.get("changes", []):
            if change.get("field", "messages") != "messages":
                continue
            valor = change.get("value") or {}
            phone_id = (valor.get("metadata") or {}).get("phone_number_id")
            if cfg["phone_number_id"] and phone_id and str(phone_id) != cfg["phone_number_id"]:
                continue
            pode_agendar = bool(assinado and phone_id and str(phone_id) == cfg["phone_number_id"])
            nomes = {}
            for contato in valor.get("contacts") or []:
                nome = (contato.get("profile") or {}).get("name")
                if nome:
                    for identificador in (contato.get("wa_id"), contato.get("user_id")):
                        if identificador:
                            nomes[identificador] = nome
            for status in valor.get("statuses") or []:
                chat_store.registrar_entrega(status.get("id"), status.get("status"))
            for msg in valor.get("messages") or []:
                telefone, bsuid = msg.get("from") or "", msg.get("from_user_id") or ""
                meta_id = msg.get("id")
                if not meta_id or not (telefone or bsuid):
                    continue
                tipo = msg.get("type") or "unsupported"
                try:
                    instante = min(int(msg["timestamp"]), int(time.time()))
                except (TypeError, ValueError, KeyError):
                    instante = int(time.time())
                conversa_id, mensagem_id, nova = chat_store.registrar_mensagem(
                    telefone=telefone, bsuid=bsuid, nome=nomes.get(telefone) or nomes.get(bsuid) or "",
                    texto=_texto_recebido(msg, tipo), tipo=tipo, direcao="received", meta_id=meta_id, instante=instante,
                )
                if nova and tipo == "text" and pode_agendar:
                    recebidas.append((conversa_id, mensagem_id))
    return recebidas


def _dentro_do_atendimento(conversa, mensagem_id):
    return (conversa and conversa["ultimo_id"] == mensagem_id and conversa["janela_24h"]
            and not conversa["ia_pausada"])


def _responder_automaticamente(conversa_id, mensagem_id):
    try:
        cfg, chave, _ = atendimento_ia.carregar_config()
        if not (cfg["automatica"] and chave and os.getenv("WHATSAPP_APP_SECRET", "").strip()):
            return
        conversa = chat_store.obter_conversa(conversa_id)
        if not _dentro_do_atendimento(conversa, mensagem_id):
            return
        resultado = atendimento_ia.sugerir_resposta(cfg, chave, conversa["mensagens"])
        if not _dentro_do_atendimento(chat_store.obter_conversa(conversa_id), mensagem_id):
            return
        if not atendimento_ia.config_publica()["automatica"]:
            return
        if resultado["transferir"]:
            chat_store.pausar_ia(conversa_id, True)
        enviar_mensagem_whatsapp(EnviarMensagemWhatsAppRequest(
            conversa_id=conversa_id, mensagem=resultado["resposta"],
        ))
    except HTTPException as exc:
        logger.warning("Atendimento automático não concluído (HTTP %s).", exc.status_code)
    except Exception:
        logger.exception("Falha no atendimento automático.")


@router.post("/webhook")
@router.post("/api/webhook/whatsapp")
async def receber_webhook(request: Request, tarefas: BackgroundTasks):
    corpo = await request.body()
    segredo = os.getenv("WHATSAPP_APP_SECRET", "").strip()
    assinado = False
    if segredo:
        esperado = "sha256=" + hmac.digest(segredo.encode(), corpo, "sha256").hex()
        recebido = request.headers.get("X-Hub-Signature-256", "")
        assinado = hmac.compare_digest(esperado.encode(), recebido.encode())
        if not assinado:
            raise HTTPException(403, "Assinatura do webhook inválida.")
    try:
        payload = json.loads(corpo)
    except (ValueError, UnicodeError) as exc:
        raise HTTPException(400, "Webhook deve conter JSON válido.") from exc
    if not isinstance(payload, dict):
        raise HTTPException(400, "Webhook inválido.")
    agendadas = await run_in_threadpool(_processar_payload, payload, assinado)
    for conversa_id, mensagem_id in agendadas:
        tarefas.add_task(_responder_automaticamente, conversa_id, mensagem_id)
    return {"status": "recebido"}



@router.post("/api/whatsapp/criar-template")
def criar_template_whatsapp(req: CriarTemplateWhatsAppRequest):
    """Cria um novo modelo de mensagem (template) na WABA via Graph API da Meta."""
    cfg = carregar_config_meta()
    token = cfg.get("access_token", "")
    waba_id = cfg.get("waba_id", "")

    if not token or not waba_id:
        raise HTTPException(
            status_code=400,
            detail="Configure o WABA ID e o Access Token na aba Ajustes (ou no Railway) antes de criar modelos.",
        )

    nome_limpo = "".join(c if (c.isalnum() or c == "_") else "_" for c in req.nome.strip().lower()).strip("_")
    if not nome_limpo:
        raise HTTPException(status_code=400, detail="Nome do modelo inválido.")
    if not req.corpo.strip():
        raise HTTPException(status_code=400, detail="O texto do modelo não pode ficar vazio.")

    url = f"https://graph.facebook.com/v21.0/{waba_id}/message_templates"
    headers = {
        "Authorization": f"Bearer {token}",
        "Content-Type": "application/json",
    }
    payload = {
        "name": nome_limpo,
        "language": (req.idioma or "pt_BR").strip(),
        "category": (req.categoria or "MARKETING").strip().upper(),
        "components": [
            {
                "type": "BODY",
                "text": req.corpo.strip(),
            }
        ],
    }

    try:
        response = requests.post(url, json=payload, headers=headers, timeout=15)
        resposta_meta = response.json()

        if response.status_code not in (200, 201):
            erro_msg = resposta_meta.get("error", {}).get("message", "Erro desconhecido ao criar template na Meta")
            raise HTTPException(status_code=400, detail=f"Erro Meta Template: {erro_msg}")

        return {
            "sucesso": True,
            "id_meta": resposta_meta.get("id"),
            "status_meta": resposta_meta.get("status", "PENDING"),
            "categoria_meta": resposta_meta.get("category", req.categoria),
            "resposta_meta": resposta_meta,
        }
    except HTTPException:
        raise
    except requests.exceptions.RequestException as e:
        raise HTTPException(status_code=500, detail=f"Falha de conexão com a Graph API da Meta: {str(e)}")


@router.get("/api/whatsapp/templates")
def listar_templates_whatsapp(
    apenas_aprovados: bool = Query(False),
    status: Optional[str] = Query(None),
):
    """Lista os modelos (templates) da WABA via Graph API da Meta."""
    cfg = carregar_config_meta()
    token = cfg.get("access_token", "")
    waba_id = cfg.get("waba_id", "")

    if not token or not waba_id:
        raise HTTPException(
            status_code=400,
            detail="Configure o WABA ID e o Access Token na aba Ajustes (ou no Railway) antes de listar modelos.",
        )

    url = f"https://graph.facebook.com/v21.0/{waba_id}/message_templates"
    headers = {
        "Authorization": f"Bearer {token}",
    }
    params = {
        "limit": 100,
    }

    try:
        response = requests.get(url, headers=headers, params=params, timeout=15)
        resposta_meta = response.json()

        if response.status_code not in (200, 201):
            erro_msg = resposta_meta.get("error", {}).get("message", "Erro desconhecido ao buscar templates na Meta")
            raise HTTPException(status_code=400, detail=f"Erro Meta Templates: {erro_msg}")

        templates_brutos = resposta_meta.get("data") or []
        templates_formatados = []

        for item in templates_brutos:
            status_item = str(item.get("status") or "").upper()
            if apenas_aprovados and status_item != "APPROVED":
                continue
            if status and status_item != status.strip().upper():
                continue

            corpo_texto = ""
            for comp in item.get("components") or []:
                if str(comp.get("type") or "").upper() == "BODY":
                    corpo_texto = comp.get("text") or ""
                    break

            templates_formatados.append({
                "id": item.get("id"),
                "name": item.get("name"),
                "language": item.get("language"),
                "category": item.get("category"),
                "status": status_item,
                "corpo": corpo_texto,
            })

        aprovados = [t for t in templates_formatados if t.get("status") == "APPROVED"]

        return {
            "sucesso": True,
            "total": len(templates_formatados),
            "templates": templates_formatados,
            "aprovados": aprovados,
        }
    except HTTPException:
        raise
    except requests.exceptions.RequestException as e:
        raise HTTPException(status_code=500, detail=f"Falha de conexão com a Graph API da Meta: {str(e)}")
