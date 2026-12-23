import logging
import os
import time
from uuid import uuid4

from fastapi import Depends, FastAPI, HTTPException
from fastapi.responses import JSONResponse
from pydantic import BaseModel
from sqlalchemy import create_engine
from sqlalchemy.engine import make_url
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import sessionmaker
from sqlalchemy.schema import CreateSchema

import atendimento_ia
import autenticacao
import chat_store
import database
import whatsapp
import whatsapp_config
from cadastro import VALIDADE_REVISOR, cadastro_revisao_permitido

logger = logging.getLogger(__name__)
SCHEMA_DEMONSTRACAO = "nwl_crm_revisao_meta"



class RegistroDemonstracao(BaseModel):
    usuario: autenticacao.NomeUsuario
    senha: autenticacao.SenhaDemonstracao


def registrar(req: RegistroDemonstracao):
    if not cadastro_revisao_permitido():
        raise HTTPException(403, "O cadastro de teste está fechado.")
    autenticacao.limitar("cadastro-demonstracao-geral", 25, 3600)
    autenticacao.limitar("cadastro-demonstracao:" + req.usuario, 5, 3600)
    if req.usuario == autenticacao.USUARIO_DEMONSTRACAO:
        raise HTTPException(409, "Este usuário já está em uso.")
    senha_hash = autenticacao.criar_hash(req.senha, minimo=8)
    try:
        with chat_store.sessoes().begin() as db:
            db.add(autenticacao.Usuario(
                id=str(uuid4()), email=req.usuario, papel="revisor",
                senha_hash=senha_hash, expira_em=int(time.time()) + VALIDADE_REVISOR,
            ))
    except IntegrityError as exc:
        raise HTTPException(409, "Este usuário já está em uso.") from exc
    return {"usuario": req.usuario}


def _url_do_banco():
    if os.getenv("CRM_REVIEW_DATABASE_URL"):
        return database.obter_url_banco_revisao(database.DATABASE_URL)
    if not database.engine or database.engine.dialect.name != "mysql":
        raise RuntimeError("Configure um banco separado para a demonstração.")
    principal = make_url(database.DATABASE_URL)
    if (principal.database or "").casefold() == SCHEMA_DEMONSTRACAO:
        raise RuntimeError("A demonstração exige um banco diferente da produção.")
    with database.engine.begin() as conexao:
        conexao.execute(CreateSchema(SCHEMA_DEMONSTRACAO, if_not_exists=True))
    return principal.set(database=SCHEMA_DEMONSTRACAO)


def _provisionar_conta(sessoes, senha_hash):
    identificador = autenticacao.ID_REVISOR_DEMONSTRACAO
    expira = int(time.time()) + VALIDADE_REVISOR
    with sessoes.begin() as db:
        usuario = db.get(autenticacao.Usuario, identificador)
        if usuario is None:
            db.add(autenticacao.Usuario(
                id=identificador, email=autenticacao.USUARIO_DEMONSTRACAO, papel="revisor",
                senha_hash=senha_hash, expira_em=expira,
            ))
        elif usuario.senha_hash != senha_hash:
            autenticacao.substituir_senha(db, usuario, senha_hash)
            usuario.expira_em = expira


class Demonstracao:
    def __init__(self, exception_handlers, leads_router):
        self.sessoes = None
        self.api = FastAPI(docs_url=None, redoc_url=None, openapi_url=None, exception_handlers=exception_handlers)
        for router in (autenticacao.router, leads_router, atendimento_ia.router, whatsapp.router,
                       whatsapp.webhook_router, whatsapp_config.router):
            self.api.include_router(router)
        self.api.add_api_route("/api/auth/opcoes", self.opcoes)
        self.api.add_api_route("/api/auth/registrar", registrar, methods=["POST"], status_code=201,
                               dependencies=[Depends(autenticacao.exigir_origem_crm)])
        self.api.add_api_route("/api/status", self.status, dependencies=[Depends(autenticacao.exigir_sessao)])

    def preparar(self):
        self.sessoes = None
        senha_hash = os.getenv("CRM_REVIEW_DEMO_PASSWORD_HASH", "").strip()
        if not senha_hash or database.revisao_dedicada():
            return
        if not senha_hash.startswith("$argon2id$"):
            logger.error("A senha da demonstração precisa de um hash Argon2id válido.")
            return
        try:
            engine = create_engine(_url_do_banco(), pool_pre_ping=True)
            chat_store.ChatBase.metadata.create_all(engine)
            database.BaseRevisao.metadata.create_all(engine)
            sessoes = sessionmaker(engine, expire_on_commit=False)
            _provisionar_conta(sessoes, senha_hash)
        except (SQLAlchemyError, ValueError, RuntimeError) as exc:
            logger.error("Demonstração indisponível: %s", type(exc).__name__)
            return
        self.sessoes = sessoes

    @staticmethod
    def opcoes():
        return {"cadastro": cadastro_revisao_permitido(), "recuperacao": False}

    @staticmethod
    def status():
        return {"status": "online", "banco_railway_conectado": True}

    async def __call__(self, scope, receive, send):
        if self.sessoes is None:
            await JSONResponse({"detail": "A demonstração está indisponível."}, status_code=503)(
                scope, receive, send,
            )
            return
        escopo = database.banco_demonstracao.set(self.sessoes)
        try:
            await self.api(scope, receive, send)
        finally:
            database.banco_demonstracao.reset(escopo)
