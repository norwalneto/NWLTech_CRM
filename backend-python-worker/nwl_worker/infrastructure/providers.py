"""Adaptadores HTTP dos provedores. Não logam dados, não seguem redirects nem repetem chamadas."""
import requests
from nwl_worker.domain.errors import WorkerError

OPENAI_URL = "https://api.openai.com/v1/responses"
APIFY_ACTOR_SYNC_URL = "https://api.apify.com/v2/acts/compass~crawler-google-places/run-sync-get-dataset-items"


def query_apify(payload: dict, token: str):
    try:
        response = requests.post(
            APIFY_ACTOR_SYNC_URL,
            json=payload,
            headers={"Authorization": f"Bearer {token}"},
            timeout=(5, 155),
            allow_redirects=False,
        )
        if response.status_code in (401, 403):
            raise WorkerError(502, "Apify recusou a credencial.")
        if response.status_code == 429:
            raise WorkerError(503, "Limite de uso do buscador atingido.")
        if not 200 <= response.status_code < 300:
            raise WorkerError(502, "Apify não concluiu a busca.")
        return response.json()
    except (requests.RequestException, ValueError):
        raise WorkerError(502, "Não foi possível obter os resultados do buscador.") from None


def query_openai(payload: dict, api_key: str):
    try:
        response = requests.post(
            OPENAI_URL, json=payload, headers={"Authorization": f"Bearer {api_key}"},
            timeout=(5, 45), allow_redirects=False,
        )
        if response.status_code in (401, 403):
            raise WorkerError(502, "OpenAI recusou a credencial cadastrada.")
        if response.status_code == 429:
            raise WorkerError(503, "Limite de uso ou saldo do projeto OpenAI atingido.")
        if not 200 <= response.status_code < 300:
            raise WorkerError(502, "OpenAI não concluiu a análise. Confira o modelo.")
        return response.json()
    except (requests.RequestException, ValueError):
        raise WorkerError(502, "Não foi possível obter a resposta da OpenAI.") from None
