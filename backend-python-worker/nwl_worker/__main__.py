"""Entrada explícita; não lê .env nem abre conexões para provedores."""
import socket
import uvicorn
from nwl_worker.interfaces.http import app
from nwl_worker.infrastructure.configuration import runtime_settings, worker_token_configured


def main() -> None:
    if not worker_token_configured():
        raise SystemExit("Defina CRM_V2_WORKER_TOKEN ASCII sem espaços, com pelo menos 24 caracteres.")
    try:
        runtime = runtime_settings()
    except ValueError as exc:
        raise SystemExit(str(exc)) from None

    options = dict(access_log=False, server_header=False, proxy_headers=False,
                   reload=False, timeout_keep_alive=5, limit_concurrency=12)
    if runtime.mode == "local":
        uvicorn.run(app, host=runtime.host, port=runtime.port, **options)
        return

    # Não dependemos do default IPV6_V6ONLY do event loop. Railway tem
    # ambientes IPv6-only e dual stack; a mesma porta atende ambos.
    try:
        listener = socket.create_server((runtime.host, runtime.port), family=socket.AF_INET6,
                                        dualstack_ipv6=True)
    except (OSError, ValueError):
        raise SystemExit("Não foi possível abrir a porta privada dual-stack do worker.") from None
    with listener:
        config = uvicorn.Config(app, host=runtime.host, port=runtime.port, **options)
        uvicorn.Server(config).run(sockets=[listener])


if __name__ == "__main__":
    main()
