import logging
from contextlib import asynccontextmanager
from typing import Optional
from fastapi import APIRouter, Depends, FastAPI, HTTPException, Query, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, Response
from pydantic import BaseModel
from dotenv import load_dotenv
from sqlalchemy.exc import SQLAlchemyError

import database
from database import (
    BASE_DIR,
    init_storage,
    exportar_leads_csv,
    listar_leads,
    salvar_novos_leads,
    atualizar_lead,
    deletar_lead,
)
from buscador import executar_busca_google_maps, formatar_link_whatsapp
import atendimento_ia
import autenticacao
import cadastro
import empresas
from demonstracao import Demonstracao
import whatsapp
import whatsapp_config
import whatsapp_embedded

load_dotenv(BASE_DIR / ".env")
init_storage()


@asynccontextmanager
async def lifespan(app):
    await run_in_threadpool(autenticacao.inicializar_admin)
    await run_in_threadpool(demonstracao.preparar)
    app.state.demonstracao_disponivel = demonstracao.sessoes is not None
    yield


app = FastAPI(title="NWL Tech CRM", lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)
crm_admin = APIRouter(prefix="/api", dependencies=[Depends(autenticacao.exigir_admin)])
crm_leads = APIRouter(prefix="/api/leads")
app.include_router(autenticacao.router)
app.include_router(cadastro.router)
app.include_router(empresas.router)
app.include_router(whatsapp_embedded.router)
app.include_router(whatsapp.router)
app.include_router(whatsapp_config.router)
app.include_router(whatsapp.webhook_router)
app.include_router(atendimento_ia.router)
logger = logging.getLogger(__name__)


@app.middleware("http")
async def evitar_cache_api(request: Request, call_next):
    response = await call_next(request)
    if request.url.path.startswith(("/api/", "/revisao/api/")):
        response.headers["Cache-Control"] = "no-store"
    return response


@app.exception_handler(RequestValidationError)
async def campos_invalidos(_request, exc):
    campos = [str(erro["loc"][-1]) for erro in exc.errors() if erro.get("loc")]
    return JSONResponse(status_code=422, content={"detail": "Confira os campos informados.", "campos": campos})


@app.exception_handler(SQLAlchemyError)
async def banco_indisponivel(_request, exc):
    logger.error("Operação de banco indisponível: %s", type(exc).__name__)
    return JSONResponse(status_code=503, content={"detail": "Banco de dados indisponível. Tente novamente."})


class BuscaRequest(BaseModel):
    nicho: str
    cidade: Optional[str] = ""
    estado: Optional[str] = ""
    raio_km: int = 15
    max_resultados: int = 20
    apenas_sem_site: bool = False
    api_key: Optional[str] = None


class NovoLeadManualRequest(BaseModel):
    nome: str
    telefone: str = ""
    cidade: str = ""
    nicho: str = ""
    website: str = ""
    observacoes: str = ""
    status_kanban: str = "NOVO"


class AtualizarLeadRequest(BaseModel):
    nome: Optional[str] = None
    telefone: Optional[str] = None
    endereco: Optional[str] = None
    cidade: Optional[str] = None
    nicho: Optional[str] = None
    website: Optional[str] = None
    status_kanban: Optional[str] = None
    observacoes: Optional[str] = None


@app.get("/")
def health_check():
    return {"status": "online"}


@app.get("/readyz")
def pronto_para_atender():
    if not autenticacao.administrador_configurado():
        raise HTTPException(503, "O acesso administrativo ainda precisa ser configurado.")
    return {"status": "pronto"}


@app.get("/api/status", dependencies=[Depends(autenticacao.exigir_sessao)])
def status_crm():
    init_storage()
    return {"status": "online", "banco_railway_conectado": database.BANCO_CONECTADO}


@crm_admin.post("/buscar", dependencies=[Depends(autenticacao.exigir_buscador)])
def iniciar_buscador(req: BuscaRequest):
    if not req.nicho.strip():
        raise HTTPException(status_code=400, detail="Informe a palavra-chave (nicho).")
    if not (req.cidade or "").strip() and not (req.estado or "").strip():
        raise HTTPException(
            status_code=400,
            detail="Informe pelo menos a cidade ou o estado.",
        )

    try:
        resultado_busca = executar_busca_google_maps(
            nicho=req.nicho,
            cidade=(req.cidade or "").strip(),
            estado=(req.estado or "").strip(),
            raio_km=req.raio_km,
            max_resultados=req.max_resultados,
            apenas_sem_site=req.apenas_sem_site,
            api_key_override=req.api_key,
        )
        resumo_banco = salvar_novos_leads(resultado_busca["leads"])

        return {
            "sucesso": True,
            "cidade_resolvida": resultado_busca["coordenadas_cidade"]["endereco_formatado"],
            "encontrados_na_busca": resultado_busca["total_encontrados"],
            "novos_salvos": resumo_banco["inseridos"],
            "duplicados_ignorados": resumo_banco["duplicados_ignorados"],
            "leads": listar_leads(),
        }
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as exc:
        logger.warning("Falha no buscador: %s", type(exc).__name__)
        raise HTTPException(status_code=500, detail="O buscador ficou indisponível. Tente novamente.") from exc


@crm_leads.get("")
def obter_leads(
    revisor_id: autenticacao.RevisorId,
    status: Optional[str] = Query(None),
    cidade: Optional[str] = Query(None),
    nicho: Optional[str] = Query(None),
    apenas_sem_site: bool = Query(False),
):
    leads = listar_leads(
        status=status,
        cidade=cidade,
        nicho=nicho,
        apenas_sem_site=apenas_sem_site,
        revisor_id=revisor_id,
    )
    return {"total": len(leads), "leads": leads}


@crm_leads.post("")
def adicionar_lead_manual(req: NovoLeadManualRequest, revisor_id: autenticacao.RevisorId):
    if not req.nome.strip():
        raise HTTPException(status_code=400, detail="O nome do lead é obrigatório.")

    novo = {
        "nome": req.nome.strip(),
        "telefone": req.telefone.strip(),
        "whatsapp_link": formatar_link_whatsapp(req.telefone),
        "cidade": req.cidade.strip(),
        "nicho": req.nicho.strip(),
        "website": req.website.strip(),
        "observacoes": req.observacoes.strip(),
        "status_kanban": req.status_kanban.upper(),
    }
    resumo = salvar_novos_leads([novo], revisor_id=revisor_id)
    return {"sucesso": True, "resumo": resumo, "leads": listar_leads(revisor_id=revisor_id)}


@crm_leads.put("/{lead_id}")
@crm_leads.patch("/{lead_id}")
def editar_lead(lead_id: str, body: AtualizarLeadRequest, revisor_id: autenticacao.RevisorId):
    atualizado = atualizar_lead(
        lead_id=lead_id,
        nome=body.nome,
        telefone=body.telefone,
        whatsapp_link=formatar_link_whatsapp(body.telefone) if body.telefone is not None else None,
        endereco=body.endereco,
        cidade=body.cidade,
        nicho=body.nicho,
        website=body.website,
        status_kanban=body.status_kanban or None,
        observacoes=body.observacoes,
        revisor_id=revisor_id,
    )

    if not atualizado:
        raise HTTPException(status_code=404, detail="Lead não encontrado.")
    return {"sucesso": True, "lead": atualizado, "leads": listar_leads(revisor_id=revisor_id)}


@crm_leads.delete("/limpar-sem-telefone")
def limpar_leads_sem_telefone(revisor_id: autenticacao.RevisorId):
    leads = listar_leads(revisor_id=revisor_id)
    removidos = 0
    for item in leads:
        tel_digitos = "".join(filter(str.isdigit, str(item.get("telefone") or "")))
        if not tel_digitos:
            lead_id = str(item.get("id") or item.get("place_id") or "")
            if lead_id and deletar_lead(lead_id, revisor_id=revisor_id):
                removidos += 1
    return {"sucesso": True, "removidos": removidos, "leads": listar_leads(revisor_id=revisor_id)}


@crm_leads.delete("/{lead_id}")
def excluir_lead(lead_id: str, revisor_id: autenticacao.RevisorId):
    removido = deletar_lead(lead_id, revisor_id=revisor_id)
    if not removido:
        raise HTTPException(status_code=404, detail="Lead não encontrado.")
    return {"sucesso": True, "leads": listar_leads(revisor_id=revisor_id)}


@crm_leads.get("/exportar/csv")
def baixar_csv(revisor_id: autenticacao.RevisorId):
    return Response(exportar_leads_csv(revisor_id), media_type="text/csv",
                    headers={"Content-Disposition": 'attachment; filename="leads.csv"'})


app.include_router(crm_admin)
app.include_router(crm_leads)


demonstracao = Demonstracao({
    RequestValidationError: campos_invalidos,
    SQLAlchemyError: banco_indisponivel,
}, crm_leads)
app.mount("/revisao", demonstracao)
