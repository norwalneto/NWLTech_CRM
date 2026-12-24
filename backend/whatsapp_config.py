import hmac
import json
import os
import re
import time
from typing import Literal
from urllib.parse import urlsplit

import requests
from cryptography.fernet import Fernet, InvalidToken
from fastapi import APIRouter, Depends, HTTPException, Request
from fastapi.concurrency import run_in_threadpool
from pydantic import BaseModel, Field, SecretStr
from sqlalchemy import BigInteger, ForeignKey, String, Text
from sqlalchemy.orm import Mapped, mapped_column

import chat_store
from autenticacao import exigir_admin, exigir_sessao, selecionar_conta, limitar, Usuario
from database import BASE_DIR, modo_revisao
from segredos import chave_credenciais

router = APIRouter(prefix="/api/whatsapp", dependencies=[Depends(selecionar_conta)])
PREFERENCIA = "whatsapp_meta"
SEGREDOS = ("verify_token", "access_token", "app_secret")
CAMPOS = ("phone_number_id", "waba_id", *SEGREDOS)
CONFIG_PATH = BASE_DIR / "whatsapp_config.json"


WEBHOOK_EMPRESAS = "/api/webhooks/whatsapp/empresas"
ID_META = r"^[0-9]{5,32}$"


class ConexaoMeta(chat_store.ChatBase):
    __tablename__ = "crm_empresa_whatsapp"

    conta_id: Mapped[str] = mapped_column(ForeignKey(Usuario.id), primary_key=True)
    waba_id: Mapped[str] = mapped_column(String(32), unique=True)
    phone_number_id: Mapped[str] = mapped_column(String(32), unique=True)
    telefone: Mapped[str] = mapped_column(String(60))
    nome_verificado: Mapped[str] = mapped_column(String(255))
    token_cifrado: Mapped[str | None] = mapped_column(Text)
    expira_em: Mapped[int | None] = mapped_column(BigInteger)
    tentativa: Mapped[str] = mapped_column(String(64))


def token_verificacao_empresas():
    fornecido = os.getenv("WHATSAPP_EMBEDDED_VERIFY_TOKEN", "").strip()
    if fornecido:
        return fornecido
    try:
        return hmac.digest(chave_credenciais(), b"NWL Tech webhook empresas v1", "sha256").hex()
    except ValueError:
        return ""


def parametros_incorporado():
    app_id = os.getenv("WHATSAPP_EMBEDDED_APP_ID", "").strip()
    config_id = os.getenv("WHATSAPP_EMBEDDED_CONFIG_ID", "").strip()
    app_secret = os.getenv("WHATSAPP_EMBEDDED_APP_SECRET", "").strip()
    verify_token = token_verificacao_empresas()
    origem = (os.getenv("WHATSAPP_EMBEDDED_PUBLIC_ORIGIN") or os.getenv("CRM_PUBLIC_ORIGIN", "")).strip().rstrip("/")
    try:
        url = urlsplit(origem)
        chave_credenciais()
    except ValueError:
        return None
    if not (re.fullmatch(ID_META, app_id) and re.fullmatch(ID_META, config_id)
            and len(app_secret) >= 16 and len(verify_token) >= 24
            and url.scheme == "https" and url.hostname and not url.username and not url.password
            and not url.path and not url.query and not url.fragment and len(origem + WEBHOOK_EMPRESAS) <= 200):
        return None
    return {
        "app_id": app_id, "config_id": config_id, "app_secret": app_secret,
        "verify_token": verify_token, "webhook": origem + WEBHOOK_EMPRESAS,
    }


def conexao_empresa(conta_id: str):
    with chat_store.sessoes()() as db:
        return db.get(ConexaoMeta, conta_id)


def _config_empresa(conexao: ConexaoMeta | None):
    cfg = dict.fromkeys(CAMPOS, "")
    if not conexao or not conexao.token_cifrado:
        return cfg
    cfg.update(phone_number_id=conexao.phone_number_id, waba_id=conexao.waba_id)
    if conexao.expira_em and conexao.expira_em <= int(time.time()):
        return cfg
    try:
        cfg["access_token"] = Fernet(chave_credenciais()).decrypt(conexao.token_cifrado.encode()).decode()
    except (InvalidToken, ValueError):
        return cfg
    cfg["app_secret"] = os.getenv("WHATSAPP_EMBEDDED_APP_SECRET", "").strip()
    cfg["verify_token"] = token_verificacao_empresas()
    return cfg


CanalAtendimento = Literal["manual", "incorporado"]


def pode_conectar_whatsapp(usuario: Usuario) -> bool:
    return usuario.papel in {"admin", "empresa"} and not modo_revisao()


def _chave_canal(conta_id: str) -> str:
    return f"whatsapp_canal_atendimento:{conta_id}"


def _canal_admin(conta_id: str, conexao: ConexaoMeta | None) -> CanalAtendimento:
    if not conexao or not conexao.token_cifrado:
        return "manual"
    preferencia = chat_store.ler_preferencia(_chave_canal(conta_id))
    return "manual" if preferencia.get("canal") == "manual" else "incorporado"


def _canal_atual_admin(conta_id: str) -> CanalAtendimento:
    return _canal_admin(conta_id, conexao_empresa(conta_id))


async def selecionar_canal_atendimento(
    request: Request, usuario: Usuario = Depends(exigir_sessao), _conta=Depends(selecionar_conta),
):
    if usuario.papel != "admin" or modo_revisao():
        yield
        return
    ativo = await run_in_threadpool(_canal_atual_admin, usuario.id)
    esperado = request.headers.get("x-crm-canal-whatsapp")
    consulta = request.method in {"GET", "HEAD", "OPTIONS"}
    if (esperado is not None and esperado != ativo) or (ativo == "incorporado" and not consulta and not esperado):
        raise HTTPException(409, "O canal do WhatsApp mudou. Atualize a página antes de continuar.")
    escopo = chat_store.conta_whatsapp.set(usuario.id if ativo == "incorporado" else None)
    try:
        yield
    finally:
        chat_store.conta_whatsapp.reset(escopo)


class ConfigCanal(BaseModel):
    canal: CanalAtendimento


class ConfigWhatsAppRequest(BaseModel):
    phone_number_id: str | None = Field(default=None, pattern=r"^[0-9]{5,32}$")
    waba_id: str | None = Field(default=None, pattern=r"^[0-9]{5,32}$")
    verify_token: SecretStr | None = Field(default=None, min_length=24, max_length=256)
    access_token: SecretStr | None = Field(default=None, min_length=8, max_length=4096)
    app_secret: SecretStr | None = Field(default=None, min_length=16, max_length=256)


def _preferencia():
    conta = chat_store.conta_whatsapp.get()
    return f"{PREFERENCIA}:{conta}" if conta else PREFERENCIA


def _ambiente(campo):
    if chat_store.conta_whatsapp.get():
        return ""
    prefixo = "CRM_REVIEW_WHATSAPP_" if modo_revisao() else "WHATSAPP_"
    return os.getenv(prefixo + campo.upper(), "").strip()


def _config_local():
    if modo_revisao():
        return {}
    try:
        dados = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
        return dados if isinstance(dados, dict) else {}
    except (OSError, ValueError):
        return {}


def carregar_config_meta():
    conta = chat_store.conta_whatsapp.get()
    if conta and not modo_revisao():
        return _config_empresa(conexao_empresa(conta))
    dados = {**_config_local(), **chat_store.ler_preferencia(_preferencia())}
    config = {}
    for campo in CAMPOS:
        fornecido = _ambiente(campo)
        cifrado = dados.get(f"{campo}_cifrado")
        if not fornecido and cifrado:
            try:
                fornecido = Fernet(chave_credenciais()).decrypt(cifrado.encode()).decode()
            except (InvalidToken, ValueError):
                config[campo] = ""
                continue
        config[campo] = fornecido or str(dados.get(campo) or "").strip()
    return config


def segredo_webhook() -> str:
    return carregar_config_meta()["app_secret"]


def graph_versao(*, incorporado=False) -> str:
    if incorporado or (chat_store.conta_whatsapp.get() and not modo_revisao()):
        versao = os.getenv("WHATSAPP_EMBEDDED_GRAPH_API_VERSION", "v27.0").strip()
    else:
        versao = os.getenv("WHATSAPP_GRAPH_API_VERSION", "v21.0").strip()
    if not re.fullmatch(r"v[0-9]{1,3}\.[0-9]{1,2}", versao):
        raise HTTPException(503, "Confira a versão da Graph API nas variáveis do backend.")
    return versao


def _config_publica():
    cfg = carregar_config_meta()
    conta = chat_store.conta_whatsapp.get()
    return {
        "webhook": f"/api/webhook/whatsapp/{conta}" if conta else "/webhook",
        "sucesso": True,
        "phone_number_id": cfg["phone_number_id"], "waba_id": cfg["waba_id"],
        "configurados": {campo: bool(cfg[campo]) for campo in CAMPOS},
        "do_ambiente": [campo for campo in CAMPOS if _ambiente(campo)],
    }


def _status_incorporado(conexao: ConexaoMeta | None):
    return {
        "disponivel": parametros_incorporado() is not None,
        "conectado": bool(_config_empresa(conexao)["access_token"]),
        "vinculado": conexao is not None,
        "autorizado": bool(conexao and conexao.token_cifrado),
        "telefone": conexao.telefone if conexao else "",
        "nome_verificado": conexao.nome_verificado if conexao else "",
        "expira_em": conexao.expira_em if conexao else None,
    }


@router.get("/config")
def obter_config_whatsapp(usuario: Usuario = Depends(exigir_sessao)):
    if not pode_conectar_whatsapp(usuario):
        return _config_publica()
    conexao = conexao_empresa(usuario.id)
    status = _status_incorporado(conexao)
    if usuario.papel == "empresa":
        return {"sucesso": True, "incorporado": True, **status}
    return {
        **_config_publica(), "coexistencia": status,
        "canal_ativo": _canal_admin(usuario.id, conexao),
    }


@router.post("/config/canal")
def escolher_canal_admin(req: ConfigCanal, usuario: Usuario = Depends(exigir_admin)):
    if modo_revisao():
        raise HTTPException(403, "A troca de canal é feita na administração de produção.")
    conexao = conexao_empresa(usuario.id)
    if req.canal == "incorporado" and (not conexao or not conexao.token_cifrado):
        raise HTTPException(409, "Conecte um número pelo Cadastro incorporado em Ajustes.")
    chat_store.salvar_preferencia(_chave_canal(usuario.id), {"canal": req.canal})
    return {"canal_ativo": req.canal}


@router.post("/config")
def salvar_config_whatsapp(req: ConfigWhatsAppRequest, usuario: Usuario = Depends(exigir_sessao)):
    if usuario.papel == "empresa":
        raise HTTPException(403, "Conecte seu WhatsApp pelo Cadastro incorporado em Ajustes.")
    if usuario.papel != "admin" and not chat_store.conta_whatsapp.get():
        raise HTTPException(403, "Crie uma conta individual para configurar seu WhatsApp.")
    valores = {campo: getattr(req, campo) for campo in CAMPOS if getattr(req, campo) is not None}
    if any(_ambiente(campo) for campo in valores):
        raise HTTPException(409, "Edite no Railway os campos fornecidos pelo ambiente.")
    atual = chat_store.ler_preferencia(_preferencia())
    for campo in SEGREDOS:
        segredo = valores.pop(campo, None)
        if segredo is not None:
            texto = segredo.get_secret_value().strip()
            if not texto or any(char.isspace() for char in texto):
                raise HTTPException(422, "Os tokens e o App Secret devem vir sem espaços.")
            try:
                atual[f"{campo}_cifrado"] = Fernet(chave_credenciais()).encrypt(texto.encode()).decode()
            except ValueError as exc:
                raise HTTPException(503, "Configure CRM_CREDENTIALS_KEY no backend para salvar segredos.") from exc
            atual.pop(campo, None)
    atual.update(valores)
    chat_store.salvar_preferencia(_preferencia(), atual)
    return _config_publica()


def _verificar_numero(cfg):
    if not all(cfg[campo] for campo in ("phone_number_id", "waba_id", "access_token")):
        raise HTTPException(409, "Preencha o ID do telefone, o ID da conta e o token de acesso.")
    if not all(re.fullmatch(r"[0-9]{5,32}", cfg[campo]) for campo in ("phone_number_id", "waba_id")):
        raise HTTPException(422, "Informe os identificadores numéricos fornecidos pela Meta.")
    url = f"https://graph.facebook.com/{graph_versao()}/{cfg['waba_id']}/phone_numbers"
    params = {"fields": "id,display_phone_number,verified_name", "limit": 100}
    for _ in range(5):
        try:
            resposta = requests.get(url, params=params, headers={"Authorization": f"Bearer {cfg['access_token']}"},
                                   timeout=(4, 8), allow_redirects=False)
            dados = resposta.json()
        except (requests.RequestException, ValueError) as exc:
            raise HTTPException(502, "A Meta não respondeu ao teste. Tente novamente.") from exc
        if not resposta.ok:
            if (dados.get("error") or {}).get("code") == 190:
                raise HTTPException(422, "O token foi recusado pela Meta. Gere um token válido e salve de novo.")
            raise HTTPException(422, "Confira o WABA ID e as permissões do token nessa conta da Meta.")
        for item in dados.get("data") or []:
            if item.get("id") == cfg["phone_number_id"]:
                return {"sucesso": True, "telefone": item.get("display_phone_number", ""),
                        "nome_verificado": item.get("verified_name", "")}
        pagina = dados.get("paging") or {}
        depois = (pagina.get("cursors") or {}).get("after")
        if not pagina.get("next") or not depois:
            break
        params["after"] = depois
    raise HTTPException(422, "O ID do telefone não foi encontrado na conta do WhatsApp informada.")


def _chamada_inscricao(cfg, metodo, recurso, params=None):
    url = f"https://graph.facebook.com/{graph_versao()}/{recurso}"
    try:
        chamada = requests.get if metodo == "GET" else requests.post
        resposta = chamada(url, params=params,
                           headers={"Authorization": f"Bearer {cfg['access_token']}"},
                           timeout=(4, 8), allow_redirects=False)
        dados = resposta.json()
    except (requests.RequestException, ValueError) as exc:
        raise HTTPException(502, "Não foi possível consultar a inscrição na Meta. Tente novamente.") from exc
    if not isinstance(dados, dict):
        raise HTTPException(502, "A Meta retornou uma resposta inesperada.")
    if not resposta.ok or dados.get("error"):
        erro = dados.get("error") or {}
        if erro.get("code") == 190:
            raise HTTPException(422, "Token recusado pela Meta. Atualize o token de acesso.")
        raise HTTPException(422, "A Meta recusou a consulta ou inscrição. Confira o WABA ID, o acesso à conta e a permissão whatsapp_business_management.")
    return dados


def _inscricoes(cfg):
    recurso = f"{cfg['waba_id']}/subscribed_apps"
    params = {"limit": 100}
    apps = set()
    reconhecidos = True
    for _ in range(5):
        dados = _chamada_inscricao(cfg, "GET", recurso, params)
        if not isinstance(dados.get("data"), list):
            raise HTTPException(502, "A Meta não confirmou a lista de aplicativos inscritos.")
        for item in dados["data"]:
            if not isinstance(item, dict):
                reconhecidos = False
                continue
            app = item.get("whatsapp_business_api_data") or item
            identificador = str(app.get("id") or "") if isinstance(app, dict) else ""
            if re.fullmatch(r"[0-9]{5,32}", identificador):
                apps.add(identificador)
            else:
                reconhecidos = False
        pagina = dados.get("paging") or {}
        depois = (pagina.get("cursors") or {}).get("after")
        if not pagina.get("next"):
            return sorted(apps), reconhecidos
        if not depois:
            break
        params["after"] = depois
    return sorted(apps), False


def _app_do_token(cfg):
    # A inspeção do próprio token exige acesso de desenvolvedor do app.
    # Alguns tokens não permitem esta consulta; a inscrição não deve ser presumida.
    try:
        dados = _chamada_inscricao(cfg, "GET", "debug_token", {"input_token": cfg["access_token"]})
    except HTTPException:
        return ""
    dados = dados.get("data") or {}
    app_id = str(dados.get("app_id") or "")
    return app_id if dados.get("is_valid") is True and re.fullmatch(r"[0-9]{5,32}", app_id) else ""


@router.post("/config/testar")
def testar_config_whatsapp(usuario: Usuario = Depends(exigir_sessao)):
    limitar("meta-config-testar:" + _preferencia(), 12, 900)
    cfg = carregar_config_meta()
    resultado = _verificar_numero(cfg)
    if usuario.papel != "admin" and not chat_store.conta_whatsapp.get():
        return resultado
    try:
        apps, completa = _inscricoes(cfg)
        app_id = _app_do_token(cfg) if apps else ""
        inscrito = True if app_id and app_id in apps else False if completa and (app_id or not apps) else None
        resultado.update(inscricao=inscrito, aplicativos=apps, app_id=app_id)
    except HTTPException as exc:
        resultado.update(inscricao=None, aviso_inscricao=exc.detail)
    return resultado


@router.post("/config/ativar-recebimento")
def ativar_recebimento_whatsapp(usuario: Usuario = Depends(exigir_sessao)):
    if usuario.papel == "empresa":
        raise HTTPException(403, "A conexão da empresa é gerenciada pelo Cadastro incorporado.")
    if usuario.papel != "admin" and not chat_store.conta_whatsapp.get():
        raise HTTPException(403, "Use uma conta individual para ativar seu WhatsApp.")
    limitar("meta-config-ativar:" + _preferencia(), 5, 900)
    cfg = carregar_config_meta()
    if not cfg["verify_token"] or not cfg["app_secret"]:
        raise HTTPException(409, "Salve o Verify Token e o App Secret e valide a URL do webhook na Meta antes de ativar.")
    resultado = _verificar_numero(cfg)
    # A Meta vincula o aplicativo do token a esta WABA; não sobrescreve a URL
    # nem remove outras inscrições. Nenhuma mensagem de teste é enviada.
    dados = _chamada_inscricao(cfg, "POST", f"{cfg['waba_id']}/subscribed_apps")
    if dados.get("success") not in (True, "true"):
        raise HTTPException(502, "A Meta não confirmou a inscrição do aplicativo.")
    resultado.update(inscricao=True)
    return resultado
