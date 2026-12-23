import hmac
import logging
import os
import secrets
import smtplib
import ssl
import time
from email.message import EmailMessage
from typing import Literal
from uuid import uuid4

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, EmailStr, Field
from sqlalchemy import Integer, String, delete, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Mapped, mapped_column

import autenticacao as auth
import chat_store
from database import modo_revisao
from segredos import chave_credenciais

router = APIRouter(prefix="/api/auth")
logger = logging.getLogger(__name__)
Finalidade = Literal["cadastro", "recuperacao"]
VALIDADE_CODIGO = 600
VALIDADE_REVISOR = 14 * 24 * 60 * 60
CODIGO_INVALIDO = "Código inválido ou expirado. Solicite um novo código, se necessário."


class Codigo(chat_store.ChatBase):
    __tablename__ = "crm_auth_codigos"

    chave: Mapped[str] = mapped_column(String(64), primary_key=True)
    envio_id: Mapped[str] = mapped_column(String(36))
    codigo_hash: Mapped[str] = mapped_column(String(64))
    versao_usuario: Mapped[str | None] = mapped_column(String(36))
    expira_em: Mapped[int] = mapped_column(Integer, index=True)
    tentativas: Mapped[int] = mapped_column(Integer, default=0)


class SolicitarCodigo(BaseModel):
    email: EmailStr
    finalidade: Finalidade


class ConfirmarCodigo(SolicitarCodigo):
    codigo: str = Field(pattern=r"^[0-9]{6}$")
    senha: auth.Password


def email_configurado() -> bool:
    campos = ("CRM_SMTP_HOST", "CRM_SMTP_USERNAME", "CRM_SMTP_PASSWORD", "CRM_EMAIL_FROM")
    if not all(os.getenv(campo, "").strip() for campo in campos):
        return False
    try:
        chave_credenciais()
        porta = int(os.getenv("CRM_SMTP_PORT", "587"))
    except ValueError:
        return False
    return 1 <= porta <= 65535 and os.getenv("CRM_SMTP_TLS", "starttls") in {"starttls", "ssl"}


def cadastro_revisao_permitido() -> bool:
    return os.getenv("CRM_REVIEW_SIGNUP", "1") == "1"


def cadastro_habilitado() -> bool:
    return modo_revisao() and cadastro_revisao_permitido()


def _exigir_email(finalidade: Finalidade):
    if finalidade == "cadastro" and not cadastro_habilitado():
        raise HTTPException(403, "O cadastro é disponibilizado no ambiente de demonstração.")
    if not email_configurado():
        raise HTTPException(503, "O envio de códigos está indisponível. Fale com a administração do CRM.")


def _hash_codigo(chave: str, envio: str, codigo: str) -> str:
    return hmac.digest(chave_credenciais(), f"nwl-code:{chave}:{envio}:{codigo}".encode(), "sha256").hex()


def _enviar_codigo(email: str, codigo: str):
    host = os.getenv("CRM_SMTP_HOST", "").strip()
    porta = int(os.getenv("CRM_SMTP_PORT", "587"))
    tls = os.getenv("CRM_SMTP_TLS", "starttls")
    usuario = os.getenv("CRM_SMTP_USERNAME", "").strip()
    senha = os.getenv("CRM_SMTP_PASSWORD", "").strip()
    if host.lower() == "smtp.gmail.com":
        senha = senha.replace(" ", "")
    mensagem = EmailMessage()
    mensagem["From"] = os.getenv("CRM_EMAIL_FROM", "").strip()
    mensagem["To"] = email
    mensagem["Subject"] = "Seu código de confirmação do NWL Tech CRM"
    mensagem.set_content(f"Seu código é {codigo}. Ele vale por 10 minutos.\n\n"
                         "Se você não solicitou esse código, pode ignorar esta mensagem.")
    contexto = ssl.create_default_context()
    try:
        conexao = smtplib.SMTP_SSL(host, porta, timeout=8, context=contexto) if tls == "ssl" else (
            smtplib.SMTP(host, porta, timeout=8)
        )
        with conexao as smtp:
            if tls == "starttls":
                smtp.starttls(context=contexto)
            smtp.login(usuario, senha)
            smtp.send_message(mensagem)
    except (smtplib.SMTPException, OSError, ValueError) as exc:
        logger.warning("Falha SMTP ao entregar um código: %s", type(exc).__name__)
        raise HTTPException(503, "Não foi possível enviar o e-mail. Tente novamente em alguns minutos.") from exc


@router.get("/opcoes")
def opcoes(request: Request):
    disponivel = email_configurado()
    demonstracao = getattr(request.app.state, "demonstracao_disponivel", False)
    return {
        "cadastro": disponivel and cadastro_habilitado(),
        "recuperacao": disponivel,
        "demonstracao": demonstracao,
        "cadastro_demonstracao": demonstracao and cadastro_revisao_permitido(),
    }


@router.post("/codigo", status_code=202, dependencies=[Depends(auth.exigir_origem_crm)])
def solicitar_codigo(req: SolicitarCodigo):
    _exigir_email(req.finalidade)
    email = auth.email_normalizado(req.email)
    auth.limitar("codigo-geral", 35, 3600)
    auth.limitar("codigo:" + email, 4, 3600)
    mensagem = {"mensagem": "Se o endereço puder continuar, o código chegará por e-mail."}
    factory = chat_store.sessoes()
    chave = auth.digest(f"{req.finalidade}:{email}")
    codigo = f"{secrets.randbelow(1000000):06d}"
    envio = str(uuid4())
    agora = int(time.time())
    with factory() as db:
        usuario = auth.localizar_usuario(db, email)
        if req.finalidade == "cadastro" and auth.usuario_ativo(usuario):
            return mensagem
        if req.finalidade == "recuperacao" and not auth.usuario_ativo(usuario):
            return mensagem
    valores = {
        "envio_id": envio, "codigo_hash": _hash_codigo(chave, envio, codigo),
        "versao_usuario": usuario.versao if req.finalidade == "recuperacao" else None,
        "expira_em": agora + VALIDADE_CODIGO, "tentativas": 0,
    }
    if secrets.randbelow(16) == 0:
        with factory.begin() as db:
            db.execute(delete(Codigo).where(Codigo.expira_em <= agora))
    with factory.begin() as db:
        trocado = db.execute(update(Codigo).where(Codigo.chave == chave,
                             Codigo.expira_em <= agora + VALIDADE_CODIGO - 60).values(**valores))
    if not trocado.rowcount:
        try:
            with factory.begin() as db:
                db.add(Codigo(chave=chave, **valores))
        except IntegrityError:
            return mensagem
    try:
        _enviar_codigo(email, codigo)
    except HTTPException:
        with factory.begin() as db:
            db.execute(delete(Codigo).where(Codigo.chave == chave, Codigo.envio_id == envio))
        raise
    return mensagem


@router.post("/confirmar", dependencies=[Depends(auth.exigir_origem_crm)])
def confirmar_codigo(req: ConfirmarCodigo):
    _exigir_email(req.finalidade)
    email = auth.email_normalizado(req.email)
    auth.limitar("confirmar-geral", 120, 900)
    auth.limitar("confirmar:" + email, 12, 900)
    factory = chat_store.sessoes()
    agora = int(time.time())
    chave = auth.digest(f"{req.finalidade}:{email}")
    with factory.begin() as db:
        tentada = db.execute(update(Codigo).where(Codigo.chave == chave, Codigo.expira_em > agora,
                             Codigo.tentativas < 5).values(tentativas=Codigo.tentativas + 1))
        atual = db.get(Codigo, chave) if tentada.rowcount else None
    if atual is None or not hmac.compare_digest(atual.codigo_hash, _hash_codigo(chave, atual.envio_id, req.codigo)):
        raise HTTPException(400, CODIGO_INVALIDO)

    senha_hash = auth.criar_hash(req.senha)
    try:
        with factory.begin() as db:
            usada = db.execute(delete(Codigo).where(Codigo.chave == chave, Codigo.envio_id == atual.envio_id,
                                                     Codigo.expira_em > int(time.time())))
            if not usada.rowcount:
                raise HTTPException(400, CODIGO_INVALIDO)
            usuario = auth.localizar_usuario(db, email)
            if (req.finalidade == "recuperacao" and auth.usuario_ativo(usuario)
                    and usuario.versao == atual.versao_usuario):
                auth.substituir_senha(db, usuario, senha_hash)
            elif req.finalidade == "cadastro" and usuario is None:
                db.add(auth.Usuario(id=str(uuid4()), email=email, senha_hash=senha_hash, papel="revisor",
                                    expira_em=agora + VALIDADE_REVISOR))
            elif (req.finalidade == "cadastro" and usuario and usuario.papel == "revisor"
                  and not auth.usuario_ativo(usuario)):
                auth.substituir_senha(db, usuario, senha_hash)
                usuario.expira_em = agora + VALIDADE_REVISOR
            else:
                raise HTTPException(400, CODIGO_INVALIDO)
    except IntegrityError as exc:
        raise HTTPException(400, CODIGO_INVALIDO) from exc
    return {"sucesso": True}
