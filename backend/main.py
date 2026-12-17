import os
from typing import Optional
from fastapi import FastAPI, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from pydantic import BaseModel
from dotenv import load_dotenv
from sqlalchemy.exc import SQLAlchemyError

import database
from database import (
    BASE_DIR,
    CSV_PATH,
    init_storage,
    sincronizar_banco_para_csv,
    listar_leads,
    salvar_novos_leads,
    atualizar_lead,
    deletar_lead,
)
from buscador import executar_busca_google_maps, formatar_link_whatsapp
import atendimento_ia
import whatsapp

load_dotenv(BASE_DIR / ".env")
init_storage()


app = FastAPI(
    title="NWL Tech CRM & Buscador API",
    version="1.3.0",
    description="Backend híbrido (CSV Raiz + Railway DB) para Mobile CRM, Buscador e WhatsApp Cloud API",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


app.include_router(whatsapp.router)
app.include_router(atendimento_ia.router)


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
    init_storage()
    try:
        cfg = whatsapp.carregar_config_meta()
    except (SQLAlchemyError, OSError, ValueError):
        cfg = {}
    return {
        "status": "online",
        "servico": "NWL Tech CRM Backend",
        "pasta_raiz_detectada": str(BASE_DIR),
        "arquivo_csv": str(CSV_PATH),
        "banco_railway_conectado": database.BANCO_CONECTADO,
        "tipo_banco": database.TIPO_BANCO_ATIVO,
        "tabela_leads_criada": database.TABELA_LEADS_CRIADA,
        "erro_banco": "Banco indisponível" if database.ERRO_CONEXAO_BANCO else None,
        "apify_api_configurada": bool(
            os.getenv("APIFY_API_TOKEN") or os.getenv("APIFY_TOKEN")
        ),
        "google_api_configurada": bool(os.getenv("GOOGLE_MAPS_API_KEY")),
        "whatsapp_api_configurada": bool(cfg.get("access_token") and cfg.get("phone_number_id")),
    }


@app.post("/api/buscar")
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
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Erro interno no buscador: {str(e)}")


@app.get("/api/leads")
def obter_leads(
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
    )
    return {"total": len(leads), "leads": leads}


@app.post("/api/leads")
def adicionar_lead_manual(req: NovoLeadManualRequest):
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
    resumo = salvar_novos_leads([novo])
    return {"sucesso": True, "resumo": resumo, "leads": listar_leads()}


def _executar_atualizacao_lead(lead_id: str, body: AtualizarLeadRequest):
    try:
        atualizado = atualizar_lead(
            lead_id=lead_id,
            nome=body.nome,
            telefone=body.telefone,
            whatsapp_link=formatar_link_whatsapp(body.telefone) if body.telefone is not None else None,
            endereco=body.endereco,
            cidade=body.cidade,
            nicho=body.nicho,
            website=body.website,
            status_kanban=body.status_kanban.upper() if body.status_kanban else None,
            observacoes=body.observacoes,
        )
    except TypeError:
        atualizado = atualizar_lead(
            lead_id=lead_id,
            status_kanban=body.status_kanban.upper() if body.status_kanban else None,
            observacoes=body.observacoes,
        )

    if not atualizado:
        raise HTTPException(status_code=404, detail="Lead não encontrado.")
    return {"sucesso": True, "lead": atualizado, "leads": listar_leads()}


@app.put("/api/leads/{lead_id}")
def editar_lead_completo(lead_id: str, body: AtualizarLeadRequest):
    return _executar_atualizacao_lead(lead_id, body)


@app.patch("/api/leads/{lead_id}")
def editar_lead_kanban(lead_id: str, body: AtualizarLeadRequest):
    return _executar_atualizacao_lead(lead_id, body)


@app.delete("/api/leads/limpar-sem-telefone")
def limpar_leads_sem_telefone():
    leads = listar_leads()
    removidos = 0
    for item in leads:
        tel_digitos = "".join(filter(str.isdigit, str(item.get("telefone") or "")))
        if not tel_digitos:
            lead_id = str(item.get("id") or item.get("place_id") or "")
            if lead_id and deletar_lead(lead_id):
                removidos += 1
    return {"sucesso": True, "removidos": removidos, "leads": listar_leads()}


@app.delete("/api/leads/{lead_id}")
def excluir_lead(lead_id: str):
    removido = deletar_lead(lead_id)
    if not removido:
        raise HTTPException(status_code=404, detail="Lead não encontrado.")
    return {"sucesso": True, "leads": listar_leads()}


@app.get("/api/leads/exportar/csv")
def baixar_csv():
    init_storage()
    sincronizar_banco_para_csv()
    return FileResponse(
        path=CSV_PATH,
        media_type="text/csv",
        filename="leads.csv",
    )
