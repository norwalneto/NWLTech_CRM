"""Adaptador de pesquisa Apify com contrato legado; somente o Java persiste leads."""
import math
from hashlib import sha256
import re
from urllib.parse import urlsplit
from nwl_worker.domain.contracts import SearchRequest, clip_java_text
from nwl_worker.domain.errors import WorkerError
from nwl_worker.application.ports import SearchGateway

def clean(value, limit: int) -> str:
    if not isinstance(value, str):
        return ""
    return clip_java_text(value.strip(), limit)


def formatar_link_whatsapp(telefone: str) -> str:
    digits = re.sub(r"\D", "", telefone)
    if len(digits) in (10, 11):
        digits = "55" + digits
    return f"https://wa.me/{digits}" if 8 <= len(digits) <= 15 else ""


def safe_website(value) -> str:
    text = clean(value, 2000)
    if not text:
        return ""
    if not text.lower().startswith(("https://", "http://")):
        if "://" in text or ":" in text.split("/", 1)[0]:
            return ""
        text = "https://" + text
    try:
        parsed = urlsplit(text)
        if parsed.scheme.lower() not in {"http", "https"} or not parsed.hostname or parsed.username or parsed.password:
            return ""
        if any(char.isspace() or ord(char) < 32 for char in text):
            return ""
    except ValueError:
        return ""
    return text


def safe_score(value) -> float:
    try:
        score = float(value or 0)
        return score if math.isfinite(score) and 0 <= score <= 5 else 0.0
    except (TypeError, ValueError, OverflowError):
        return 0.0


def executar_busca(req: SearchRequest, *, search_enabled: bool, configured_token: str, gateway: SearchGateway) -> dict:
    if not search_enabled:
        raise WorkerError(503, "Buscador pago desabilitado no worker local.")
    secret = req.api_key_override or req.api_key
    token = secret.get_secret_value().strip() if secret else ""
    token = token or configured_token
    if not token:
        raise WorkerError(409, "Credencial Apify não configurada.")

    local = ", ".join(part for part in (req.cidade, req.estado, "Brasil") if part)
    payload = {
        "searchStringsArray": [f"{req.nicho} {local}"],
        "locationQuery": local,
        "maxCrawledPlacesPerSearch": req.max_resultados,
        "language": "pt-BR",
    }
    # O ator legado não enviava raio geográfico. Não fingimos aplicar esse filtro.
    records = gateway(payload, token)

    if not isinstance(records, list):
        raise WorkerError(502, "Formato de resposta do buscador não reconhecido.")
    leads = []
    seen = set()
    for item in records:
        if not isinstance(item, dict):
            continue
        nome = clean(item.get("title") or item.get("name"), 255)
        if not nome:
            continue
        raw_website = clean(item.get("website"), 4000)
        website = safe_website(raw_website)
        # "Sem site" significa sem site informado pela fonte, não URL malformada.
        if req.apenas_sem_site and raw_website:
            continue
        phone = clean(item.get("phone") or item.get("phoneUnformatted"), 60)
        pid = (item.get("placeId") or "") if isinstance(item.get("placeId"), str) else ""
        # A resposta de um provedor pode conter Unicode malformado.
        pid = clip_java_text(pid.strip(), 2 * len(pid))
        # IDs Google normais mantêm o prefixo legado. Um ID longo não pode
        # exceder o campo Java de 120 caracteres nem ser truncado (colisões).
        if len(pid.encode("utf-16-le")) // 2 > 114:
            place_id = "apify_sha256_" + sha256(pid.encode("utf-8")).hexdigest()
        else:
            place_id = f"apify_{pid}" if pid else ""
        endereco = clean(item.get("address"), 2000)
        dedupe = place_id or f"{nome.casefold()}|{endereco.casefold()}"
        if dedupe in seen:
            continue
        seen.add(dedupe)
        reviews = item.get("reviewsCount")
        try:
            reviews = str(max(0, int(reviews or 0)))[:30]
        except (ValueError, TypeError, OverflowError):
            reviews = "0"
        leads.append({
            "place_id": place_id,
            "nome": nome,
            "telefone": phone,
            "whatsapp_link": formatar_link_whatsapp(phone),
            "endereco": endereco,
            "cidade": clean(item.get("city") or req.cidade or req.estado, 120),
            "nicho": req.nicho,
            "website": website,
            "tem_site": bool(raw_website),
            "avaliacao": safe_score(item.get("totalScore")),
            "total_avaliacoes": reviews,
            "status_kanban": "NOVO",
            "observacoes": "Site informado pela fonte, mas URL inválida; verificar manualmente." if raw_website and not website else "",
        })
        if len(leads) >= req.max_resultados:
            break
    return {
        "coordenadas_cidade": {"endereco_formatado": local, "raio_km": req.raio_km, "raio_aplicado": False},
        "raio_aplicado": False,
        "total_encontrados": len(leads),
        "leads": leads,
    }




