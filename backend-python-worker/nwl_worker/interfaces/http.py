"""Serviço interno stateless. Só o Spring Boot chama os provedores por esta fronteira."""
import hmac
from typing import Callable
from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, Response
from nwl_worker.domain.contracts import AnalyzeRequest, AnalyzeResponse, SearchRequest
from nwl_worker.application.intelligence import analisar
from nwl_worker.application.search import executar_busca
from nwl_worker.domain.errors import WorkerError
from nwl_worker.infrastructure.configuration import (enabled, configured_apify_token, worker_token,
    worker_token_configured, runtime_mode, runtime_settings)
from nwl_worker.infrastructure.providers import query_apify, query_openai

MAX_BODY_BYTES = 4 * 1024 * 1024


class InternalBoundary:
    """Autentica antes de interpretar o JSON; limita corpo inclusive sem Content-Length."""
    def __init__(self, app: Callable):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        async def reject(code: int, detail: str):
            await JSONResponse({"detail": detail}, status_code=code, headers={"Cache-Control": "no-store"})(scope, receive, send)

        # Also fail closed if someone imports ASGI directly, bypassing __main__.
        mode = runtime_mode()
        try:
            runtime_valid = runtime_settings().mode == mode
        except ValueError:
            runtime_valid = False

        # Railway HTTP healthchecks do not carry our service token. This sole
        # exception returns an empty status only, never flags, data or keys.
        if mode == "railway" and scope.get("path") == "/readyz" and scope.get("method") in {"GET", "HEAD"}:
            ready = runtime_valid and worker_token_configured()
            await Response(status_code=204 if ready else 503, headers={"Cache-Control": "no-store"})(scope, receive, send)
            return
        if not runtime_valid:
            await reject(503, "Configuração privada do worker indisponível.")
            return

        token = worker_token().encode("utf-8")
        if not worker_token_configured():
            await reject(503, "Worker local sem credencial de serviço.")
            return
        headers = scope.get("headers", [])
        authorization = [value for key, value in headers if key.lower() == b"authorization"]
        custom = [value for key, value in headers if key.lower() == b"x-crm-worker-token"]
        supplied = b""
        if len(authorization) == 1 and not custom:
            scheme, sep, value = authorization[0].partition(b" ")
            if scheme.lower() == b"bearer" and sep:
                supplied = value
        elif len(custom) == 1 and not authorization:
            supplied = custom[0]
        if not supplied or not hmac.compare_digest(supplied, token):
            await reject(401, "Credencial de serviço inválida.")
            return
        lengths = [v for k, v in headers if k.lower() == b"content-length"]
        if len(lengths) > 1:
            await reject(400, "Requisição inválida.")
            return
        if lengths:
            try:
                content_length = int(lengths[0])
                if content_length < 0:
                    raise ValueError()
            except ValueError:
                await reject(400, "Requisição inválida.")
                return
            if content_length > MAX_BODY_BYTES:
                await reject(413, "Corpo da requisição excede o limite.")
                return
        body = bytearray()
        while True:
            message = await receive()
            if message["type"] == "http.disconnect":
                return
            if message["type"] != "http.request":
                continue
            body.extend(message.get("body", b""))
            if len(body) > MAX_BODY_BYTES:
                await reject(413, "Corpo da requisição excede o limite.")
                return
            if not message.get("more_body", False):
                break
        delivered = False

        async def replay():
            nonlocal delivered
            if not delivered:
                delivered = True
                return {"type": "http.request", "body": bytes(body), "more_body": False}
            return await receive()

        async def safe_send(message):
            if message["type"] == "http.response.start":
                message = dict(message, headers=[(k, v) for k, v in message.get("headers", []) if k.lower() != b"cache-control"] + [(b"cache-control", b"no-store")])
            await send(message)

        await self.app(scope, replay, safe_send)


app = FastAPI(title="NWL CRM Worker Internal", docs_url=None, redoc_url=None, openapi_url=None, debug=False)
app.add_middleware(InternalBoundary)


@app.exception_handler(WorkerError)
async def worker_failure(_request: Request, exc: WorkerError):
    return JSONResponse({"detail": exc.detail}, status_code=exc.status_code)


@app.exception_handler(RequestValidationError)
async def invalid_request(_request: Request, _exc: RequestValidationError):
    # Nunca devolva 'input'/'ctx' do Pydantic; a chave pode estar no JSON inválido.
    return JSONResponse({"detail": "Dados internos inválidos."}, status_code=422)


@app.get("/internal/health")
def health():
    return {
        "status": "ok",
        "buscador_habilitado": enabled("CRM_V2_ENABLE_PAID_SEARCH"),
        "openai_habilitada": enabled("CRM_V2_ENABLE_OPENAI"),
    }


@app.post("/internal/search")
def search(req: SearchRequest):
    return executar_busca(
        req, search_enabled=enabled("CRM_V2_ENABLE_PAID_SEARCH"),
        configured_token=configured_apify_token(), gateway=query_apify,
    )


@app.post("/internal/ai/analyze", response_model=AnalyzeResponse)
def analyze(req: AnalyzeRequest):
    return analisar(
        req, openai_enabled=enabled("CRM_V2_ENABLE_OPENAI"),
        service_token=worker_token(), gateway=query_openai,
    )



