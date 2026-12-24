"""Configuração local/Railway; nenhuma leitura de arquivos de segredo."""
import os
import re
from dataclasses import dataclass


def enabled(name: str) -> bool:
    return os.getenv(name, "").strip().lower() == "true"


def configured_apify_token() -> str:
    return (
        os.getenv("CRM_V2_APIFY_TOKEN", "").strip()
        or os.getenv("APIFY_API_TOKEN", "").strip()
        or os.getenv("APIFY_TOKEN", "").strip()
    )


def worker_token() -> str:
    return os.getenv("CRM_V2_WORKER_TOKEN", "").strip()


@dataclass(frozen=True)
class WorkerRuntime:
    mode: str
    host: str
    port: int


def runtime_mode() -> str:
    return os.getenv("CRM_V2_WORKER_RUNTIME", "local").strip().lower()


def runtime_settings() -> WorkerRuntime:
    """Local is always loopback; Railway must be explicitly selected and private."""
    mode = runtime_mode()
    if mode == "local":
        return WorkerRuntime("local", "127.0.0.1", 8091)
    if mode != "railway":
        raise ValueError("CRM_V2_WORKER_RUNTIME deve ser local ou railway.")

    private_domain = os.getenv("RAILWAY_PRIVATE_DOMAIN", "").strip()
    if not os.getenv("RAILWAY_ENVIRONMENT_ID", "").strip() or not re.fullmatch(
        r"[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)*\.railway\.internal", private_domain
    ):
        raise ValueError("O modo Railway exige um ambiente e domínio privado Railway válidos.")
    if os.getenv("RAILWAY_PUBLIC_DOMAIN", "").strip() or os.getenv("RAILWAY_TCP_PROXY_DOMAIN", "").strip():
        raise ValueError("O worker não pode receber domínio público ou TCP proxy.")

    port = os.getenv("PORT", "").strip()
    if not re.fullmatch(r"[0-9]{1,5}", port) or not 1 <= int(port) <= 65535:
        raise ValueError("O modo Railway exige PORT entre 1 e 65535.")
    # Ambientes antigos Railway podem resolver a rede privada apenas em IPv6.
    return WorkerRuntime("railway", "::", int(port))


def worker_token_configured() -> bool:
    # Mesmo mínimo do cliente Java, usando ASCII sem espaços de um token de serviço.
    token = worker_token()
    return len(token) >= 24 and all(33 <= ord(char) <= 126 for char in token)
