"""Cadastro incorporado da Meta para a administração e contas empresariais."""
import json
import logging
import os
import re
import secrets
import time
from typing import Annotated

import requests
from cryptography.fernet import Fernet, InvalidToken
from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field, SecretStr
from sqlalchemy import ForeignKey, Integer, String, Text, delete, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Mapped, mapped_column

import autenticacao as auth
import chat_store
from segredos import chave_credenciais
from whatsapp_config import (
    ConexaoMeta, ID_META, carregar_config_meta, graph_versao, parametros_incorporado, pode_conectar_whatsapp,
)

router = APIRouter(prefix="/api/whatsapp/incorporado")
logger = logging.getLogger(__name__)
ESCOPO_GESTAO = "whatsapp_business_management"
ESCOPO_MENSAGENS = "whatsapp_business_messaging"
ESCOPO_WHATSAPP = {ESCOPO_GESTAO, ESCOPO_MENSAGENS}


class TentativaMeta(chat_store.ChatBase):
    __tablename__ = "crm_empresa_whatsapp_tentativas"

    chave: Mapped[str] = mapped_column(String(64), primary_key=True)
    conta_id: Mapped[str] = mapped_column(ForeignKey(auth.Usuario.id), index=True)
    sessao_hash: Mapped[str] = mapped_column(String(64))
    expira_em: Mapped[int] = mapped_column(Integer, index=True)
    selecao_cifrada: Mapped[str | None] = mapped_column(Text)


class DadosAutorizacao(BaseModel):
    tentativa: SecretStr = Field(min_length=43, max_length=43)
    codigo: SecretStr = Field(min_length=8, max_length=4096)
    waba_id: str = Field(pattern=ID_META)
    phone_number_id: str | None = Field(default=None, pattern=ID_META)

class SelecionarNumero(BaseModel):
    tentativa: SecretStr = Field(min_length=43, max_length=43)
    phone_number_id: str = Field(pattern=ID_META)


def titular_do_canal(usuario: Annotated[auth.Usuario, Depends(auth.exigir_sessao)]):
    if not pode_conectar_whatsapp(usuario):
        raise HTTPException(403, "Entre no CRM de produção para conectar seu WhatsApp.")
    return usuario


def _parametros():
    cfg = parametros_incorporado()
    if not cfg:
        raise HTTPException(503, "A NWL Tech ainda precisa habilitar a conexão com a Meta.")
    return cfg


def _nova_tentativa(request: Request, conta_id: str, selecao_cifrada: str | None = None):
    tentativa = secrets.token_urlsafe(32)
    agora = int(time.time())
    with chat_store.sessoes().begin() as db:
        db.execute(delete(TentativaMeta).where(TentativaMeta.expira_em <= agora))
        db.add(TentativaMeta(
            chave=auth.digest(tentativa), conta_id=conta_id, selecao_cifrada=selecao_cifrada,
            sessao_hash=auth.digest(auth._token_cookie(request)), expira_em=agora + (600 if selecao_cifrada else 900),
        ))
    return tentativa


def _consumir_tentativa(request: Request, conta_id: str, tentativa: SecretStr, *, selecao=False):
    chave = auth.digest(tentativa.get_secret_value())
    etapa = TentativaMeta.selecao_cifrada.is_not(None) if selecao else TentativaMeta.selecao_cifrada.is_(None)
    condicoes = (
        TentativaMeta.chave == chave, TentativaMeta.conta_id == conta_id,
        TentativaMeta.sessao_hash == auth.digest(auth._token_cookie(request)),
        TentativaMeta.expira_em > int(time.time()), etapa,
    )
    with chat_store.sessoes().begin() as db:
        atual = db.scalar(select(TentativaMeta).where(*condicoes))
        if atual is None or db.execute(delete(TentativaMeta).where(*condicoes)).rowcount != 1:
            raise HTTPException(409, "Esta tentativa expirou. Abra novamente a conexão pelo CRM.")
        return chave, atual.selecao_cifrada


@router.post("/iniciar")
def iniciar(request: Request, usuario: Annotated[auth.Usuario, Depends(titular_do_canal)]):
    cfg = _parametros()
    auth.limitar("meta-incorporado-iniciar:" + usuario.id, 12, 900)
    return {
        "tentativa": _nova_tentativa(request, usuario.id), "app_id": cfg["app_id"],
        "config_id": cfg["config_id"], "versao": graph_versao(incorporado=True),
    }


def _graph(metodo, recurso, *, token="", params=None, dados=None):
    url = f"https://graph.facebook.com/{graph_versao(incorporado=True)}/{recurso}"
    cabecalhos = {"Authorization": f"Bearer {token}"} if token else {}
    try:
        resposta = requests.request(metodo, url, params=params, json=dados, headers=cabecalhos,
                                    timeout=(4, 10), allow_redirects=False)
        conteudo = resposta.json()
    except (requests.RequestException, ValueError):
        raise HTTPException(502, "A Meta não respondeu. Volte a Ajustes e tente conectar novamente.") from None
    if not isinstance(conteudo, dict):
        raise HTTPException(502, "A Meta retornou uma resposta inesperada.")
    if not 200 <= resposta.status_code < 300 or conteudo.get("error"):
        erro = conteudo.get("error")
        codigo = erro.get("code") if isinstance(erro, dict) else None
        logger.warning("Operação do Cadastro incorporado recusada (HTTP %s; código %s).",
                       resposta.status_code, codigo if isinstance(codigo, int) else "indisponível")
        motivo = "A Meta recusou a autorização. Confira o acesso do seu Facebook à conta do WhatsApp Business."
        if codigo == 190:
            motivo = "A autorização da Meta expirou ou foi recusada. Inicie uma nova conexão."
        raise HTTPException(422, motivo)
    return conteudo


def _autorizar(req: DadosAutorizacao, cfg):
    dados = _graph("GET", "oauth/access_token", params={
        "client_id": cfg["app_id"], "client_secret": cfg["app_secret"],
        "code": req.codigo.get_secret_value(),
    })
    token = dados.get("access_token")
    if not isinstance(token, str) or not re.fullmatch(r"[A-Za-z0-9_.|~-]{8,4096}", token):
        raise HTTPException(502, "A Meta não retornou uma credencial de integração válida.")
    debug = _graph("GET", "debug_token", params={"input_token": token},
                   token=f'{cfg["app_id"]}|{cfg["app_secret"]}').get("data")
    if not isinstance(debug, dict) or debug.get("is_valid") is not True or str(debug.get("app_id")) != cfg["app_id"]:
        raise HTTPException(422, "A autorização pertence a outro aplicativo ou não está mais válida.")
    if not ESCOPO_WHATSAPP.issubset(debug.get("scopes") or []):
        raise HTTPException(422, "Autorize as permissões de gerenciamento e mensagens do WhatsApp na Meta.")
    wabas_autorizadas = {
        item["scope"]: {str(alvo) for alvo in item["target_ids"]}
        for item in (debug.get("granular_scopes") or [])
        if isinstance(item, dict) and item.get("scope") in ESCOPO_WHATSAPP
        and isinstance(item.get("target_ids"), list) and item["target_ids"]
    }
    if (req.waba_id not in wabas_autorizadas.get(ESCOPO_GESTAO, set())
            or any(req.waba_id not in ids for ids in wabas_autorizadas.values())):
        raise HTTPException(422, "A conta do WhatsApp selecionada não foi autorizada pela Meta.")
    prazos = [debug.get(campo) for campo in ("expires_at", "data_access_expires_at")]
    expira_em = min((prazo for prazo in prazos if type(prazo) is int and prazo > 0), default=None)
    if expira_em and expira_em <= int(time.time()):
        raise HTTPException(422, "O acesso à conta do WhatsApp venceu. Autorize novamente.")
    return token, expira_em


def _numeros_coexistentes(waba_id, phone_number_id, token):
    parametros = {"fields": "id,is_on_biz_app,platform_type,verified_name,display_phone_number", "limit": 100}
    elegiveis = {}
    for _ in range(5):
        dados = _graph("GET", f"{waba_id}/phone_numbers", token=token, params=parametros)
        if not isinstance(dados.get("data"), list):
            raise HTTPException(502, "A Meta não confirmou os números da conta.")
        for item in dados["data"]:
            if not isinstance(item, dict):
                continue
            identificador = str(item.get("id") or "")
            if not re.fullmatch(ID_META, identificador) or (phone_number_id and identificador != phone_number_id):
                continue
            if item.get("is_on_biz_app") is True and item.get("platform_type") == "CLOUD_API":
                numero = {
                    "id": identificador,
                    "display_phone_number": str(item.get("display_phone_number") or "")[:60],
                    "verified_name": str(item.get("verified_name") or "")[:255],
                }
                if phone_number_id:
                    return [numero]
                elegiveis[identificador] = numero
        pagina = dados.get("paging") or {}
        if not pagina.get("next"):
            break
        depois = (pagina.get("cursors") or {}).get("after")
        if not depois or depois == parametros.get("after"):
            raise HTTPException(502, "A Meta não confirmou a lista de números da conta.")
        parametros["after"] = depois
    else:
        raise HTTPException(422, "A conta tem vários números. Selecione um número ao autorizar na Meta.")
    if not elegiveis:
        raise HTTPException(422, "Confirme a opção de conectar seu número do WhatsApp Business por coexistência na Meta.")
    return list(elegiveis.values())


def _reservar(conta_id, waba_id, numero, tentativa):
    phone_id = str(numero["id"])
    legado = carregar_config_meta()
    if (waba_id in {legado["waba_id"], os.getenv("CRM_REVIEW_WHATSAPP_WABA_ID")}
            or phone_id in {legado["phone_number_id"], os.getenv("CRM_REVIEW_WHATSAPP_PHONE_NUMBER_ID")}):
        raise HTTPException(409, "Este número ou conta do WhatsApp já está em uso em outro atendimento do CRM.")

    try:
        with chat_store.sessoes().begin() as db:
            existente = db.get(ConexaoMeta, conta_id, with_for_update=True)
            if existente:
                if (existente.waba_id, existente.phone_number_id) != (waba_id, phone_id):
                    raise HTTPException(409, "Esta empresa já tem um número vinculado. Reconecte o mesmo número.")
                existente.tentativa = tentativa
            else:
                db.add(ConexaoMeta(
                    conta_id=conta_id, waba_id=waba_id, phone_number_id=phone_id, tentativa=tentativa,
                    telefone=str(numero.get("display_phone_number") or "")[:60],
                    nome_verificado=str(numero.get("verified_name") or "")[:255],
                ))
    except IntegrityError as exc:
        raise HTTPException(409, "Este número ou conta do WhatsApp já está vinculado no CRM.") from exc


def _ativar(cfg, conta_id, waba_id, numero, token, expira_em, chave):
    cofre = Fernet(chave_credenciais())
    _reservar(conta_id, waba_id, numero, chave)
    inscricao = _graph("POST", f"{waba_id}/subscribed_apps", token=token, dados={
        "override_callback_uri": cfg["webhook"], "verify_token": cfg["verify_token"],
    })
    if inscricao.get("success") is not True:
        raise HTTPException(502, "A Meta não confirmou o recebimento de mensagens. Reconecte o número em Ajustes.")

    telefone = numero["display_phone_number"]
    nome = numero["verified_name"]
    with chat_store.sessoes().begin() as db:
        alterada = db.execute(update(ConexaoMeta).where(
            ConexaoMeta.conta_id == conta_id, ConexaoMeta.tentativa == chave,
        ).values(
            token_cifrado=cofre.encrypt(token.encode()).decode(), expira_em=expira_em,
            telefone=telefone, nome_verificado=nome,
        ))
        if alterada.rowcount != 1:
            raise HTTPException(409, "Há uma conexão mais recente em andamento. Volte a Ajustes.")
    return {"conectado": True, "telefone": telefone, "nome_verificado": nome}


@router.post("/concluir")
def concluir(req: DadosAutorizacao, request: Request, usuario: Annotated[auth.Usuario, Depends(titular_do_canal)]):
    cfg = _parametros()
    auth.limitar("meta-incorporado-concluir:" + usuario.id, 12, 900)
    chave, _ = _consumir_tentativa(request, usuario.id, req.tentativa)

    token, expira_em = _autorizar(req, cfg)
    with chat_store.sessoes()() as db:
        anterior = db.get(ConexaoMeta, usuario.id)
    if anterior and anterior.waba_id != req.waba_id:
        raise HTTPException(409, "Esta empresa já tem uma conta do WhatsApp vinculada.")
    telefone_id = req.phone_number_id or (anterior.phone_number_id if anterior else None)
    numeros = _numeros_coexistentes(req.waba_id, telefone_id, token)
    if len(numeros) == 1:
        return _ativar(cfg, usuario.id, req.waba_id, numeros[0], token, expira_em, chave)

    selecao = json.dumps({"waba_id": req.waba_id, "token": token, "expira_em": expira_em, "numeros": numeros})
    cifrada = Fernet(chave_credenciais()).encrypt(selecao.encode()).decode()
    return {"tentativa_escolha": _nova_tentativa(request, usuario.id, cifrada), "numeros": numeros}


@router.post("/selecionar-numero")
def selecionar_numero(req: SelecionarNumero, request: Request, usuario: Annotated[auth.Usuario, Depends(titular_do_canal)]):
    cfg = _parametros()
    auth.limitar("meta-incorporado-concluir:" + usuario.id, 12, 900)
    chave, cifrada = _consumir_tentativa(request, usuario.id, req.tentativa, selecao=True)
    try:
        selecao = json.loads(Fernet(chave_credenciais()).decrypt(cifrada.encode(), ttl=600))
    except (InvalidToken, ValueError) as exc:
        raise HTTPException(409, "A escolha do número expirou. Inicie uma nova conexão.") from exc
    numero = next((item for item in selecao["numeros"] if item["id"] == req.phone_number_id), None)
    if not numero:
        raise HTTPException(422, "Selecione um número da conta autorizada na Meta.")
    if selecao["expira_em"] and selecao["expira_em"] <= int(time.time()):
        raise HTTPException(422, "A autorização da Meta venceu. Inicie uma nova conexão.")
    return _ativar(cfg, usuario.id, selecao["waba_id"], numero, selecao["token"], selecao["expira_em"], chave)
