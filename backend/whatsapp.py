import hmac
import json
import logging
import os
import re
import time
from typing import Literal, Optional

import requests
from fastapi import APIRouter, BackgroundTasks, Depends, HTTPException, Query, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import PlainTextResponse
from pydantic import BaseModel, Field
from sqlalchemy import select

import atendimento_ia
import chat_store
from autenticacao import ID_ADMIN, ID_REVISOR_DEMONSTRACAO, Usuario, exigir_sessao, limitar, usuario_ativo
from database import modo_revisao, listar_leads
from whatsapp_config import (
    ConexaoMeta, WEBHOOK_EMPRESAS, carregar_config_meta, graph_versao, segredo_webhook,
    selecionar_canal_atendimento, token_verificacao_empresas,
)

router = APIRouter(dependencies=[Depends(selecionar_canal_atendimento)])
webhook_router = APIRouter()
logger = logging.getLogger(__name__)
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
    nome: str = Field(min_length=1, max_length=512)
    categoria: str = Field(default="MARKETING", pattern=r"^(MARKETING|UTILITY|AUTHENTICATION)$")
    idioma: str = Field(default="pt_BR", max_length=16)
    corpo: str = Field(min_length=1, max_length=1024)


class LeituraRequest(BaseModel):
    mensagem_id: int = Field(gt=0)


class ArquivamentoRequest(BaseModel):
    arquivada: bool
    motivo: str = Field(default="", max_length=240)


def _canal_compartilhado():
    return modo_revisao() and not chat_store.conta_whatsapp.get()


def destinatarios_revisao():
    return {numero for valor in os.getenv("CRM_REVIEW_RECIPIENTS", "").split(",")
            if (numero := chat_store.telefone_internacional(valor))}


@router.get("/api/whatsapp/conversas")
def listar_conversas_whatsapp(resumo: bool = False, estado: Literal["ativas", "arquivadas", "todas"] = "ativas"):
    conversas = chat_store.listar_conversas(resumo=resumo, estado=estado)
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


@router.put("/api/whatsapp/conversas/{conversa_id}/arquivamento")
def alterar_arquivamento(conversa_id: str, req: ArquivamentoRequest, usuario: Usuario = Depends(exigir_sessao)):
    if not chat_store.definir_arquivamento(conversa_id, req.arquivada, req.motivo.strip(), usuario.id):
        raise HTTPException(404, "Conversa não encontrada.")
    return detalhar_conversa(conversa_id)


def _post_meta(pedido: dict, cfg: dict):
    url = f"https://graph.facebook.com/{graph_versao()}/{cfg['phone_number_id']}/messages"
    try:
        resp = requests.post(url, json=pedido, headers={"Authorization": f"Bearer {cfg['access_token']}"},
                             timeout=(5, 15))
        dados = resp.json()
    except (requests.RequestException, ValueError) as exc:
        raise HTTPException(502, "Conexão com a Meta interrompida. Confira a conversa antes de tentar novamente.") from exc
    if not resp.ok:
        erro = dados.get("error") or {}
        if erro.get("code") == 190:
            if chat_store.conta_whatsapp.get() and not modo_revisao():
                raise HTTPException(400, "A autorização da Meta venceu ou foi revogada. Reconecte o WhatsApp em Ajustes.")
            raise HTTPException(400, "A Meta recusou o token do WhatsApp. Confira a configuração do backend.")
        if erro.get("code") == 131030:
            raise HTTPException(400, "A Meta não autorizou este destinatário de teste. Confira o número completo na lista de destinatários autorizados da Meta.")
        if erro.get("code") == 131047:
            raise HTTPException(400, "A janela de 24 horas expirou. Use um modelo aprovado para iniciar a conversa.")
        raise HTTPException(400, f"Erro da Meta: {erro.get('message') or 'envio recusado'}")
    mensagens = dados.get("messages") or []
    meta_id = mensagens[0].get("id") if mensagens else None
    if not meta_id:
        raise HTTPException(502, "A Meta não confirmou o envio da mensagem.")
    return dados, meta_id


def _telefone_para_envio(telefone, informado):
    # O WA ID retornado pela Meta pode vir sem o 9; só usamos a versão longa
    # quando ela foi informada pelo usuário ou existe na agenda da própria conta.
    alternativo = chat_store.variante_celular_br(telefone)
    if not alternativo or len(alternativo) <= len(telefone):
        return telefone
    if informado == alternativo:
        return informado
    if _canal_compartilhado():
        return alternativo if alternativo in destinatarios_revisao() else telefone
    conta = chat_store.conta_whatsapp.get()
    for lead in listar_leads(revisor_id=None if conta == ID_ADMIN and not modo_revisao() else conta):
        numero = lead.get("telefone") or ""
        if not numero:
            link = re.match(r"^https?://wa\.me/(\d+)(?:[/?#]|$)", lead.get("whatsapp_link") or "", re.I)
            numero = "+" + link.group(1) if link else ""
        if chat_store.telefone_internacional(numero) == alternativo:
            return alternativo
    return telefone


def _enviar(destino: DestinoWhatsApp, conteudo: dict, texto: str):
    cfg = carregar_config_meta()
    if not cfg["access_token"] or not cfg["phone_number_id"]:
        raise HTTPException(400, "Configure o token e o ID do número do WhatsApp no backend.")

    conversa = chat_store.obter_conversa(destino.conversa_id) if destino.conversa_id else None
    if destino.conversa_id and conversa is None:
        raise HTTPException(404, "Conversa não encontrada neste canal do WhatsApp.")
    informado = chat_store.telefone_internacional(destino.telefone)
    telefone = _telefone_para_envio((conversa or {}).get("telefone") or informado, informado)
    bsuid = (conversa or {}).get("bsuid", "")
    if not telefone and not bsuid:
        raise HTTPException(422, "Selecione um contato ou digite um telefone com DDD.")
    if _canal_compartilhado():
        if not telefone or telefone not in destinatarios_revisao():
            raise HTTPException(403, "Use um dos números autorizados para o teste do WhatsApp.")
        limitar("whatsapp-envios-revisao", 30, 3600)
    para = {"to": telefone} if telefone else {"recipient": bsuid}
    dados, meta_id = _post_meta({
        "messaging_product": "whatsapp", "recipient_type": "individual", **para, **conteudo,
    }, cfg)

    contatos = dados.get("contacts") or []
    confirmado = contatos[0] if contatos else {}
    telefone = chat_store.preservar_celular_completo(telefone, str(confirmado.get("wa_id") or ""))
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


def _validar_desafio(hub_mode, hub_verify_token, hub_challenge, esperado):
    if not esperado:
        raise HTTPException(503, "Configure o token de verificação do WhatsApp.")
    if hub_mode == "subscribe" and hub_challenge and hmac.compare_digest((hub_verify_token or "").encode(), esperado.encode()):
        return PlainTextResponse(hub_challenge or "")
    raise HTTPException(403, "Token de verificação do webhook inválido.")


def _validar_conta(conta_id: str):
    with chat_store.sessoes()() as db:
        usuario = db.get(Usuario, conta_id)
        if (not usuario_ativo(usuario) or usuario.papel != "revisor"
                or usuario.id == ID_REVISOR_DEMONSTRACAO or usuario.id != conta_id):
            raise HTTPException(404, "Integração indisponível.")


async def _canal_pessoal(conta_id: str):
    await run_in_threadpool(_validar_conta, conta_id)
    token = chat_store.conta_whatsapp.set(conta_id)
    try:
        yield
    finally:
        chat_store.conta_whatsapp.reset(token)


@webhook_router.get("/api/webhook/whatsapp/{conta_id}", dependencies=[Depends(_canal_pessoal)])
@webhook_router.get("/webhook")
@webhook_router.get("/api/webhook/whatsapp")
def verificar_webhook(
    hub_mode: Optional[str] = Query(None, alias="hub.mode"),
    hub_verify_token: Optional[str] = Query(None, alias="hub.verify_token"),
    hub_challenge: Optional[str] = Query(None, alias="hub.challenge"),
):
    return _validar_desafio(hub_mode, hub_verify_token, hub_challenge, carregar_config_meta()["verify_token"])


@webhook_router.get(WEBHOOK_EMPRESAS)
def verificar_webhook_empresas(
    hub_mode: Optional[str] = Query(None, alias="hub.mode"),
    hub_verify_token: Optional[str] = Query(None, alias="hub.verify_token"),
    hub_challenge: Optional[str] = Query(None, alias="hub.challenge"),
):
    if modo_revisao():
        raise HTTPException(404)
    return _validar_desafio(
        hub_mode, hub_verify_token, hub_challenge, token_verificacao_empresas(),
    )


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


def _instante_meta(msg: dict):
    try:
        return min(int(msg["timestamp"]), int(time.time()))
    except (TypeError, ValueError, KeyError):
        return int(time.time())


def _processar_mensagens(valor: dict, destinos=None):
    recebidas = []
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
        if destinos is not None and not any(chat_store.telefones_equivalentes(telefone, d) for d in destinos):
            continue
        if not meta_id or not (telefone or bsuid):
            continue
        tipo = msg.get("type") or "unsupported"
        conversa_id, mensagem_id, nova = chat_store.registrar_mensagem(
            telefone=telefone, bsuid=bsuid, nome=nomes.get(telefone) or nomes.get(bsuid) or "",
            texto=_texto_recebido(msg, tipo), tipo=tipo, direcao="received", meta_id=meta_id,
            instante=_instante_meta(msg),
        )
        if nova and tipo == "text" and destinos is None:
            recebidas.append((conversa_id, mensagem_id))
    return recebidas


def _processar_payload(payload: dict):
    cfg = carregar_config_meta()
    recebidas = []
    destinos = destinatarios_revisao() if _canal_compartilhado() else None
    for entry in payload.get("entry", []):
        for change in entry.get("changes", []):
            if change.get("field", "messages") != "messages":
                continue
            valor = change.get("value") or {}
            phone_id = (valor.get("metadata") or {}).get("phone_number_id")
            if cfg["phone_number_id"] and str(phone_id) == cfg["phone_number_id"]:
                recebidas.extend(_processar_mensagens(valor, destinos))
    return recebidas


def _processar_ecos(valor: dict):
    for msg in valor.get("message_echoes") or []:
        telefone, bsuid = msg.get("to") or "", msg.get("to_user_id") or ""
        meta_id = msg.get("id")
        if not meta_id or not (telefone or bsuid):
            continue
        tipo = msg.get("type") or "unsupported"
        chat_store.registrar_mensagem(
            telefone=telefone, bsuid=bsuid, texto=_texto_recebido(msg, tipo),
            tipo=tipo, direcao="sent", meta_id=meta_id, instante=_instante_meta(msg),
        )
        chat_store.registrar_entrega(meta_id, "sent")


def _processar_payload_empresas(payload: dict):
    if payload.get("object") != "whatsapp_business_account":
        return []
    eventos = []
    for entry in payload.get("entry") or []:
        waba_id = str(entry.get("id") or "")
        for change in entry.get("changes") or []:
            campo = change.get("field")
            if campo not in {"messages", "smb_message_echoes"}:
                continue
            valor = change.get("value") or {}
            phone_id = str((valor.get("metadata") or {}).get("phone_number_id") or "")
            if waba_id and phone_id:
                eventos.append((waba_id, phone_id, campo, valor))

    if not eventos:
        return []
    with chat_store.sessoes()() as db:
        query = select(ConexaoMeta).join(Usuario).where(
            Usuario.papel.in_(("admin", "empresa")),
            ConexaoMeta.phone_number_id.in_({evento[1] for evento in eventos}),
        )
        contas = {(canal.waba_id, canal.phone_number_id): canal.conta_id for canal in db.scalars(query)}
    respostas = []
    for waba_id, phone_id, campo, valor in eventos:
        conta_id = contas.get((waba_id, phone_id))
        if conta_id is None:
            continue
        contexto = chat_store.conta_whatsapp.set(conta_id)
        try:
            if campo == "smb_message_echoes":
                _processar_ecos(valor)
            else:
                respostas.extend((conta_id, c, m) for c, m in _processar_mensagens(valor))
        finally:
            chat_store.conta_whatsapp.reset(contexto)
    return respostas


def _dentro_do_atendimento(conversa, mensagem_id):
    return (conversa and conversa["ultimo_id"] == mensagem_id and conversa["janela_24h"]
            and not conversa["ia_pausada"] and not conversa["arquivada"])


def _responder_automaticamente(conversa_id, mensagem_id):
    try:
        cfg, chave, _ = atendimento_ia.carregar_config()
        if not (cfg["automatica"] and chave and segredo_webhook()):
            return
        conversa = chat_store.obter_conversa(conversa_id)
        if not _dentro_do_atendimento(conversa, mensagem_id):
            return
        resultado = atendimento_ia.sugerir_resposta(
            cfg, chave, conversa["mensagens"], conta_id=chat_store.conta_whatsapp.get() or ID_ADMIN,
        )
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


def _responder_no_canal(conta_id, conversa_id, mensagem_id):
    token = chat_store.conta_whatsapp.set(conta_id)
    try:
        _responder_automaticamente(conversa_id, mensagem_id)
    finally:
        chat_store.conta_whatsapp.reset(token)


async def _ler_webhook_assinado(request: Request, segredo: str):
    if not segredo:
        raise HTTPException(503, "Configure o App Secret da Meta para receber mensagens.")
    corpo = bytearray()
    async for bloco in request.stream():
        corpo.extend(bloco)
        if len(corpo) > 3 * 1024 * 1024:
            raise HTTPException(413, "Evento do WhatsApp acima do tamanho permitido.")
    esperado = "sha256=" + hmac.digest(segredo.encode(), corpo, "sha256").hex()
    recebido = request.headers.get("X-Hub-Signature-256", "")
    if not hmac.compare_digest(esperado.encode(), recebido.encode()):
        raise HTTPException(403, "Assinatura do webhook inválida.")
    try:
        payload = json.loads(corpo)
    except (ValueError, UnicodeError) as exc:
        raise HTTPException(400, "Webhook deve conter JSON válido.") from exc
    if not isinstance(payload, dict):
        raise HTTPException(400, "Webhook inválido.")
    return payload


@webhook_router.post("/api/webhook/whatsapp/{conta_id}", dependencies=[Depends(_canal_pessoal)])
@webhook_router.post("/webhook")
@webhook_router.post("/api/webhook/whatsapp")
async def receber_webhook(request: Request, tarefas: BackgroundTasks):
    payload = await _ler_webhook_assinado(request, segredo_webhook())
    agendadas = await run_in_threadpool(_processar_payload, payload)
    for conversa_id, mensagem_id in agendadas:
        tarefas.add_task(_responder_no_canal, chat_store.conta_whatsapp.get(), conversa_id, mensagem_id)
    return {"status": "recebido"}


@webhook_router.post(WEBHOOK_EMPRESAS)
async def receber_webhook_empresas(request: Request, tarefas: BackgroundTasks):
    if modo_revisao():
        raise HTTPException(404)
    payload = await _ler_webhook_assinado(request, os.getenv("WHATSAPP_EMBEDDED_APP_SECRET", "").strip())
    agendadas = await run_in_threadpool(_processar_payload_empresas, payload)
    for conta_id, conversa_id, mensagem_id in agendadas:
        tarefas.add_task(_responder_no_canal, conta_id, conversa_id, mensagem_id)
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

    if _canal_compartilhado():
        limitar("whatsapp-modelos-revisao", 10, 86400)

    nome_limpo = "".join(c if (c.isalnum() or c == "_") else "_" for c in req.nome.strip().lower()).strip("_")
    if not nome_limpo:
        raise HTTPException(status_code=400, detail="Nome do modelo inválido.")
    if not req.corpo.strip():
        raise HTTPException(status_code=400, detail="O texto do modelo não pode ficar vazio.")

    url = f"https://graph.facebook.com/{graph_versao()}/{waba_id}/message_templates"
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
        response = requests.post(url, json=payload, headers=headers, timeout=15, allow_redirects=False)
        resposta_meta = response.json()

        if response.status_code not in (200, 201):
            erro_msg = resposta_meta.get("error", {}).get("message", "Erro desconhecido ao criar template na Meta")
            raise HTTPException(status_code=400, detail=f"Erro Meta Template: {str(erro_msg).replace(token, '[oculto]')}")

        if not resposta_meta.get("id"):
            raise HTTPException(502, "A Meta não confirmou a criação do modelo. Atualize a lista antes de tentar novamente.")
        status_meta = str(resposta_meta.get("status") or "UNKNOWN").upper()
        categoria_meta = resposta_meta.get("category") or req.categoria
        return {
            "sucesso": True,
            "id_meta": resposta_meta["id"],
            "status_meta": status_meta,
            "categoria_meta": categoria_meta,
            "template": {"id": resposta_meta["id"], "name": nome_limpo, "language": payload["language"],
                         "category": categoria_meta, "status": status_meta, "corpo": req.corpo.strip()},
        }
    except HTTPException:
        raise
    except (requests.RequestException, ValueError) as exc:
        raise HTTPException(502, "Não foi possível consultar a Graph API da Meta.") from exc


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

    url = f"https://graph.facebook.com/{graph_versao()}/{waba_id}/message_templates"
    headers = {
        "Authorization": f"Bearer {token}",
    }
    params = {"limit": 100, "fields": "id,name,language,category,status,components"}
    templates_formatados = []
    vistos = set()
    completa = False
    try:
        for _ in range(10):
            response = requests.get(url, headers=headers, params=params, timeout=(4, 10), allow_redirects=False)
            resposta_meta = response.json()
            if not response.ok:
                erro_msg = str((resposta_meta.get("error") or {}).get("message") or "Consulta recusada pela Meta")
                raise HTTPException(400, f"Erro Meta Templates: {erro_msg.replace(token, '[oculto]')}")
            if not isinstance(resposta_meta.get("data"), list):
                raise HTTPException(502, "A Meta não confirmou a lista de modelos.")
            for item in resposta_meta["data"]:
                status_item = str(item.get("status") or "UNKNOWN").upper()
                if apenas_aprovados and status_item != "APPROVED":
                    continue
                if status and status_item != status.strip().upper():
                    continue
                chave = (item.get("name"), item.get("language"))
                if chave in vistos:
                    continue
                vistos.add(chave)
                corpo = next((comp.get("text") or "" for comp in item.get("components") or []
                              if str(comp.get("type") or "").upper() == "BODY"), "")
                templates_formatados.append({
                    "id": item.get("id"), "name": item.get("name"), "language": item.get("language"),
                    "category": item.get("category"), "status": status_item, "corpo": corpo,
                })
            pagina = resposta_meta.get("paging") or {}
            depois = (pagina.get("cursors") or {}).get("after")
            if not pagina.get("next"):
                completa = True
                break
            if not depois:
                break
            params["after"] = depois
        return {
            "sucesso": True, "total": len(templates_formatados), "completa": completa,
            "templates": templates_formatados,
            "aprovados": [t for t in templates_formatados if t["status"] == "APPROVED"],
        }
    except HTTPException:
        raise
    except (requests.RequestException, ValueError) as exc:
        raise HTTPException(502, "Não foi possível consultar os modelos na Meta.") from exc
