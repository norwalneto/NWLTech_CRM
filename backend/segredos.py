import base64
import hmac
import os

from cryptography.fernet import Fernet, MultiFernet


def chave_credenciais() -> bytes:
    chave = os.getenv("CRM_CREDENTIALS_KEY", "").strip().encode()
    Fernet(chave)  # Valida o formato antes de habilitar o armazenamento de segredos.
    return chave


def cofre_ia() -> MultiFernet:
    chaves = []
    if os.getenv("CRM_CREDENTIALS_KEY"):
        chaves.append(Fernet(chave_credenciais()))
    legado = os.getenv("CRM_ADMIN_TOKEN", "").strip().encode()
    if legado:
        chave_legada = hmac.digest(legado, b"NWLTech CRM OpenAI credential v1", "sha256")
        chaves.append(Fernet(base64.urlsafe_b64encode(chave_legada)))
    return MultiFernet(chaves)
