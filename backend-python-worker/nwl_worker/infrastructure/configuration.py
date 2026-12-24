"""Configuração local; nenhuma leitura de arquivos de segredo."""
import os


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
