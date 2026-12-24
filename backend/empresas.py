"""Convites para contas individuais de empresas no banco de produção."""
import secrets
import time
from uuid import uuid4

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, EmailStr, Field, SecretStr
from sqlalchemy import Integer, String, delete, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Mapped, mapped_column

import autenticacao as auth
import chat_store
import database

router = APIRouter(prefix="/api/empresas")
VALIDADE_CONVITE = 48 * 3600
CONVITE_INVALIDO = "O convite expirou ou já foi usado. Peça um novo convite à NWL Tech."


class ConviteEmpresa(chat_store.ChatBase):
    __tablename__ = "crm_empresa_convites"

    email: Mapped[str] = mapped_column(String(254), primary_key=True)
    token_hash: Mapped[str] = mapped_column(String(64), unique=True)
    expira_em: Mapped[int] = mapped_column(Integer, index=True)


class CriarConvite(BaseModel):
    email: EmailStr


class AceitarConvite(BaseModel):
    convite: SecretStr = Field(min_length=43, max_length=43)
    senha: auth.Password


def _producao():
    if database.modo_revisao():
        raise HTTPException(404, "Os convites empresariais ficam no CRM de produção.")
    if database.SessionLocal is None:
        raise HTTPException(503, "O banco da empresa está indisponível.")


@router.post("/convites", status_code=201, dependencies=[Depends(auth.exigir_admin)])
def criar_convite(req: CriarConvite):
    _producao()
    auth.limitar("convites-empresa", 40, 3600)
    email = auth.email_normalizado(req.email)
    convite = secrets.token_urlsafe(32)
    agora = int(time.time())
    with chat_store.sessoes().begin() as db:
        if auth.localizar_usuario(db, email):
            raise HTTPException(409, "Este e-mail já tem uma conta no CRM.")
        db.execute(delete(ConviteEmpresa).where(ConviteEmpresa.expira_em <= agora))
        db.merge(ConviteEmpresa(email=email, token_hash=auth.digest(convite), expira_em=agora + VALIDADE_CONVITE))
    return {"caminho": "/cadastro-empresa#" + convite}


@router.post("/convites/aceitar", status_code=201, dependencies=[Depends(auth.exigir_origem_crm)])
def aceitar_convite(req: AceitarConvite):
    _producao()
    auth.limitar("aceitar-convites-empresa", 60, 900)
    chave = auth.digest(req.convite.get_secret_value())
    sessoes = chat_store.sessoes()
    with sessoes() as db:
        convite = db.scalar(select(ConviteEmpresa).filter_by(token_hash=chave))
        if not convite or convite.expira_em <= int(time.time()):
            raise HTTPException(410, CONVITE_INVALIDO)
        email = convite.email
    auth.limitar("aceitar-convite:" + chave, 8, 900)
    senha_hash = auth.criar_hash(req.senha)

    try:
        with sessoes.begin() as db:
            consumido = db.execute(delete(ConviteEmpresa).where(
                ConviteEmpresa.token_hash == chave, ConviteEmpresa.expira_em > int(time.time()),
            ))
            if consumido.rowcount != 1:
                raise HTTPException(410, CONVITE_INVALIDO)
            db.add(auth.Usuario(id=str(uuid4()), email=email, senha_hash=senha_hash, papel="empresa"))
    except IntegrityError as exc:
        raise HTTPException(409, "Este e-mail já tem uma conta no CRM.") from exc
    return {"email": email}
