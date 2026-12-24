"""Entrada explícita local, sem ler .env ou iniciar conexões externas."""
import uvicorn
from nwl_worker.interfaces.http import app
from nwl_worker.infrastructure.configuration import worker_token

if __name__ == "__main__":
    if len(worker_token().encode("utf-8")) < 24:
        raise SystemExit("Defina CRM_V2_WORKER_TOKEN com pelo menos 24 caracteres antes de iniciar o worker.")
    uvicorn.run(
        app, host="127.0.0.1", port=8091, access_log=False, server_header=False,
        reload=False, timeout_keep_alive=5, limit_concurrency=12,
    )



