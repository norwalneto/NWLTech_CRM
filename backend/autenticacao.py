import hmac
import os
import re
import secrets
import time
from contextlib import contextmanager
from hashlib import sha256
from threading import BoundedSemaphore
from typing import Annotated, Literal
from urllib.parse import urlsplit
from uuid import uuid4

from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError
from argon2.low_level import Type
from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, EmailStr, Field, SecretStr, StringConstraints, TypeAdapter
from sqlalchemy import ForeignKey, Integer, String, delete, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Mapped, mapped_column

import chat_store
from database import banco_demonstracao, modo_revisao

router = APIRouter(prefix="/api/auth")
COOKIE = "__Host-nwl_session"
COOKIE_LOCAL = "nwl_local_session"
COOKIE_DEMONSTRACAO = "__Host-nwl_demo_session"
COOKIE_DEMONSTRACAO_LOCAL = "nwl_local_demo_session"
ID_ADMIN = "admin"
ID_REVISOR_DEMONSTRACAO = "revisor-meta"
USUARIO_DEMONSTRACAO = "admin"
DURACAO_SESSAO = 12 * 60 * 60
INVALIDAS = "E-mail ou senha incorretos."
Password = Annotated[SecretStr, Field(min_length=14, max_length=128)]
SenhaDemonstracao = Annotated[SecretStr, Field(min_length=8, max_length=128)]
NomeUsuario = Annotated[str, StringConstraints(
    strip_whitespace=True, to_lower=True, pattern=r"^[A-Za-z0-9][A-Za-z0-9._-]{2,31}$",
)]
hasher = PasswordHasher(time_cost=3, memory_cost=65536, parallelism=1, type=Type.ID)
hash_ausente = hasher.hash(secrets.token_urlsafe(32))
limite_argon2 = BoundedSemaphore(2)


class Usuario(chat_store.ChatBase):
    __tablename__ = "crm_auth_usuarios"

    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    email: Mapped[str] = mapped_column(String(254), unique=True)
    senha_hash: Mapped[str] = mapped_column(String(255))
    papel: Mapped[str] = mapped_column(String(12))
    versao: Mapped[str] = mapped_column(String(36), default=lambda: str(uuid4()))
    expira_em: Mapped[int | None] = mapped_column(Integer)


class Sessao(chat_store.ChatBase):
    __tablename__ = "crm_auth_sessoes"

    token_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    usuario_id: Mapped[str] = mapped_column(ForeignKey(Usuario.id), index=True)
    versao: Mapped[str] = mapped_column(String(36))
    expira_em: Mapped[int] = mapped_column(Integer, index=True)


class Limite(chat_store.ChatBase):
    __tablename__ = "crm_auth_limites"

    chave: Mapped[str] = mapped_column(String(64), primary_key=True)
    usos: Mapped[int] = mapped_column(Integer)
    expira_em: Mapped[int] = mapped_column(Integer, index=True)


class Acesso(BaseModel):
    email: EmailStr | Literal["admin"] | None = None
    usuario: NomeUsuario | None = None
    senha: SecretStr = Field(min_length=1, max_length=128)


class MudancaSenha(BaseModel):
    senha_atual: SecretStr = Field(min_length=1, max_length=128)
    nova_senha: SenhaDemonstracao


def digest(valor: str) -> str:
    return sha256(valor.encode()).hexdigest()


def email_normalizado(email: str) -> str:
    return str(email).casefold()


@contextmanager
def _vaga_argon2():
    if not limite_argon2.acquire(timeout=3):
        raise HTTPException(503, "O serviço de autenticação está ocupado. Tente novamente.")
    try:
        yield
    finally:
        limite_argon2.release()


def senha_confere(senha: SecretStr, hash_salvo: str) -> bool:
    try:
        with _vaga_argon2():
            return hasher.verify(hash_salvo, senha.get_secret_value())
    except (InvalidHashError, VerificationError):
        return False


def criar_hash(senha: SecretStr, *, minimo: int = 14) -> str:
    if not minimo <= len(senha.get_secret_value()) <= 128:
        raise ValueError(f"Use uma senha de {minimo} a 128 caracteres.")
    with _vaga_argon2():
        return hasher.hash(senha.get_secret_value())


def localizar_usuario(db, email: str):
    return db.scalar(select(Usuario).where(Usuario.email == email_normalizado(email)))


def usuario_ativo(usuario: Usuario | None) -> bool:
    if usuario is None:
        return False
    if banco_demonstracao.get() is not None and usuario.papel != "revisor":
        return False
    if usuario.papel == "admin":
        return True
    if usuario.papel == "empresa":
        return not modo_revisao()
    return usuario.papel == "revisor" and modo_revisao() and (usuario.expira_em or 0) > int(time.time())


def pode_buscar(usuario: Usuario) -> bool:
    emails_permitidos = {
        email_normalizado(email.strip())
        for email in os.getenv("CRM_SEARCH_ALLOWED_EMAILS", "").split(",")
        if email.strip()
    }
    return (usuario.papel == "admin" and not modo_revisao()
            and email_normalizado(usuario.email) in emails_permitidos)


def conta_publica(usuario: Usuario):
    return {"email": usuario.email, "papel": usuario.papel, "revisao": modo_revisao(),
            "pode_buscar": pode_buscar(usuario)}


def administrador_configurado() -> bool:
    with chat_store.sessoes()() as db:
        return db.get(Usuario, ID_ADMIN) is not None


def inicializar_admin():
    email = os.getenv("CRM_ADMIN_EMAIL", "").strip()
    senha_hash = os.getenv("CRM_ADMIN_PASSWORD_HASH", "").strip()
    senha_legada = os.getenv("CRM_ADMIN_BOOTSTRAP_PASSWORD", "")
    if not (email or senha_hash or senha_legada) or administrador_configurado():
        return
    if not senha_hash and senha_legada:
        if not 1 <= len(senha_legada) <= 128 or senha_legada.startswith("${{") or any(c in senha_legada for c in "\r\n"):
            raise RuntimeError("A senha inicial do administrador não está disponível para a migração.")
        with _vaga_argon2():
            senha_hash = hasher.hash(senha_legada)
    if not senha_hash.startswith("$argon2id$"):
        raise RuntimeError("Configure CRM_ADMIN_PASSWORD_HASH com a ferramenta de contas do CRM.")
    email = email_normalizado(TypeAdapter(EmailStr).validate_python(email))
    try:
        with chat_store.sessoes().begin() as db:
            db.add(Usuario(id=ID_ADMIN, email=email, senha_hash=senha_hash, papel="admin"))
    except IntegrityError:
        with chat_store.sessoes()() as db:
            if db.get(Usuario, ID_ADMIN) is None:
                raise


def limitar(escopo: str, maximo: int, janela: int):
    agora = int(time.time())
    expira = agora - agora % janela + janela
    chave = digest(f"{escopo}:{janela}:{expira}")
    factory = chat_store.sessoes()
    if secrets.randbelow(64) == 0:
        with factory.begin() as db:
            db.execute(delete(Limite).where(Limite.expira_em <= agora))

    def incrementar() -> bool:
        with factory.begin() as db:
            resultado = db.execute(update(Limite).where(Limite.chave == chave, Limite.usos < maximo)
                                   .values(usos=Limite.usos + 1))
            if resultado.rowcount:
                return True
            if db.get(Limite, chave):
                raise HTTPException(429, "Muitas tentativas. Aguarde para tentar novamente.",
                                    headers={"Retry-After": str(expira - agora)})
        return False

    if incrementar():
        return
    try:
        with factory.begin() as db:
            db.add(Limite(chave=chave, usos=1, expira_em=expira))
    except IntegrityError:
        if not incrementar():
            raise


def http_local(request: Request) -> bool:
    if os.getenv("RAILWAY_ENVIRONMENT") or os.getenv("CRM_LOCAL_HTTP") != "1":
        return False
    host = request.headers.get("x-crm-gateway-host") or request.headers.get("host", "")
    try:
        return urlsplit(f"//{host}").hostname in {"localhost", "127.0.0.1", "::1"}
    except ValueError:
        return False


def exigir_origem_crm(request: Request):
    origem = request.headers.get("origin")
    host = request.headers.get("x-crm-gateway-host") or request.headers.get("host", "")
    protocolo = "http" if http_local(request) else "https"
    esperada = os.getenv("CRM_PUBLIC_ORIGIN", "").rstrip("/") or f"{protocolo}://{host}"
    if (request.headers.get("x-crm-request") != "1"
            or request.headers.get("sec-fetch-site") not in {None, "same-origin", "none"}
            or (origem is not None and origem != esperada)):
        raise HTTPException(403, "Origem da solicitação inválida.")


def _cookie(request: Request) -> str:
    if banco_demonstracao.get() is not None:
        return COOKIE_DEMONSTRACAO_LOCAL if http_local(request) else COOKIE_DEMONSTRACAO
    return COOKIE_LOCAL if http_local(request) else COOKIE


def _token_cookie(request: Request) -> str:
    token = request.cookies.get(_cookie(request), "")
    return token if re.fullmatch(r"[A-Za-z0-9_-]{43}", token) else ""


def exigir_sessao(request: Request) -> Usuario:
    if request.method not in {"GET", "HEAD", "OPTIONS"}:
        exigir_origem_crm(request)
    token = _token_cookie(request)
    if token:
        with chat_store.sessoes()() as db:
            usuario = db.scalar(select(Usuario).join(Sessao, Usuario.id == Sessao.usuario_id).where(
                Sessao.token_hash == digest(token), Sessao.expira_em > int(time.time()),
                Usuario.versao == Sessao.versao,
            ))
            if usuario_ativo(usuario):
                return usuario
    raise HTTPException(401, "Entre com sua conta para continuar.")


def id_revisor(usuario: Annotated[Usuario, Depends(exigir_sessao)]) -> str | None:
    return usuario.id if usuario.papel in {"empresa", "revisor"} else None


RevisorId = Annotated[str | None, Depends(id_revisor)]


async def selecionar_conta(usuario: Annotated[Usuario, Depends(exigir_sessao)]):
    identificador = None if usuario.id == ID_REVISOR_DEMONSTRACAO else id_revisor(usuario)
    token = chat_store.conta_whatsapp.set(identificador)
    try:
        yield
    finally:
        chat_store.conta_whatsapp.reset(token)


def exigir_admin(usuario: Annotated[Usuario, Depends(exigir_sessao)]):
    if usuario.papel != "admin":
        raise HTTPException(403, "Esse recurso é reservado à administração.")
    return usuario



def exigir_buscador(usuario: Annotated[Usuario, Depends(exigir_admin)]):
    if not pode_buscar(usuario):
        raise HTTPException(403, "O Buscador é reservado aos administradores autorizados.")


def _criar_sessao(request: Request, response: Response, usuario: Usuario):
    token = secrets.token_urlsafe(32)
    antigo = _token_cookie(request)
    agora = int(time.time())
    expira = min(agora + DURACAO_SESSAO, usuario.expira_em or agora + DURACAO_SESSAO)
    with chat_store.sessoes().begin() as db:
        db.execute(delete(Sessao).where(Sessao.expira_em <= agora))
        if antigo:
            db.execute(delete(Sessao).where(Sessao.token_hash == digest(antigo)))
        db.add(Sessao(token_hash=digest(token), usuario_id=usuario.id, versao=usuario.versao, expira_em=expira))
    response.set_cookie(_cookie(request), token, max_age=max(0, expira - agora),
                        secure=not http_local(request), httponly=True, samesite="lax", path="/")


def _limpar_cookie(request: Request, response: Response):
    response.delete_cookie(_cookie(request), secure=not http_local(request), httponly=True,
                           samesite="lax", path="/")


def substituir_senha(db, usuario: Usuario, senha_hash: str):
    usuario.senha_hash = senha_hash
    usuario.versao = str(uuid4())
    db.execute(delete(Sessao).where(Sessao.usuario_id == usuario.id))


def _identificador_de_login(req: Acesso, demonstracao: bool):
    if demonstracao:
        if req.email is None:
            return req.usuario
        if req.email == USUARIO_DEMONSTRACAO and req.usuario is None:
            return req.email
        return None
    if req.usuario is None and req.email != USUARIO_DEMONSTRACAO:
        return req.email
    return None


@router.post("/login", dependencies=[Depends(exigir_origem_crm)])
def login(req: Acesso, request: Request, response: Response):
    limitar("login-geral", 120, 900)
    demonstracao = banco_demonstracao.get() is not None
    erro_acesso = "Usuário ou senha incorretos." if demonstracao else INVALIDAS
    identificador = _identificador_de_login(req, demonstracao)
    if not identificador:
        raise HTTPException(401, erro_acesso)
    limitar("login:" + email_normalizado(identificador), 10, 900)
    with chat_store.sessoes()() as db:
        usuario = localizar_usuario(db, identificador)
    confere = senha_confere(req.senha, usuario.senha_hash if usuario else hash_ausente)
    if not (confere and usuario_ativo(usuario)):
        raise HTTPException(401, erro_acesso)
    _criar_sessao(request, response, usuario)
    return conta_publica(usuario)


@router.get("/sessao")
def sessao(usuario: Annotated[Usuario, Depends(exigir_sessao)]):
    return conta_publica(usuario)


@router.post("/sair", status_code=204, response_class=Response, dependencies=[Depends(exigir_origem_crm)])
def sair(request: Request, response: Response):
    token = _token_cookie(request)
    if token:
        with chat_store.sessoes().begin() as db:
            db.execute(delete(Sessao).where(Sessao.token_hash == digest(token)))
    _limpar_cookie(request, response)


@router.post("/senha", status_code=204, response_class=Response)
def alterar_senha(req: MudancaSenha, request: Request, response: Response,
                  usuario: Annotated[Usuario, Depends(exigir_sessao)]):
    if usuario.id == ID_REVISOR_DEMONSTRACAO:
        raise HTTPException(403, "A senha da demonstração é gerenciada pela NWL Tech.")
    limitar("senha:" + usuario.id, 8, 900)
    if not senha_confere(req.senha_atual, usuario.senha_hash):
        raise HTTPException(400, "Senha atual incorreta.")
    try:
        minimo = 8 if banco_demonstracao.get() is not None else 14
        senha_hash = criar_hash(req.nova_senha, minimo=minimo)
    except ValueError as exc:
        raise HTTPException(422, str(exc)) from exc
    with chat_store.sessoes().begin() as db:
        atual = db.scalar(select(Usuario).where(Usuario.id == usuario.id).with_for_update())
        if not hmac.compare_digest(atual.versao, usuario.versao):
            raise HTTPException(409, "A senha já foi alterada. Entre novamente.")
        substituir_senha(db, atual, senha_hash)
    _limpar_cookie(request, response)
