import os
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

from cryptography.fernet import Fernet
from fastapi.testclient import TestClient
from pydantic import SecretStr

EMAIL_ADMIN = "dono@example.com"
SENHA_ADMIN = "teste-senha-admin-2026"
ORIGEM = "https://crm.example.com"
MUTACAO = {"X-CRM-Request": "1", "Origin": ORIGEM}
CHAVE = Fernet.generate_key().decode()


def preparar_teste(stack, variaveis=None, preparar_pasta=None):
    pasta = Path(stack.enter_context(TemporaryDirectory()))
    if preparar_pasta:
        preparar_pasta(pasta)
    stack.enter_context(patch.dict(os.environ, {
        "PORT": "8000", "CRM_LOCAL_HTTP": "0", "CRM_DATA_DIR": str(pasta),
        "DATABASE_URL": f"sqlite:///{pasta / 'producao.sqlite3'}",
        "CRM_REVIEW_DATABASE_URL": f"sqlite:///{pasta / 'revisao.sqlite3'}",
        "CRM_PUBLIC_ORIGIN": ORIGEM, "CRM_REVIEW_MODE": "0",
        "CRM_SEARCH_ALLOWED_EMAILS": EMAIL_ADMIN, "CRM_REVIEW_DEMO_PASSWORD_HASH": "", "CRM_REVIEW_SIGNUP": "1", "CRM_CREDENTIALS_KEY": CHAVE, "CRM_ADMIN_EMAIL": "",
        "CRM_ADMIN_PASSWORD_HASH": "", "WHATSAPP_APP_SECRET": "", "WHATSAPP_VERIFY_TOKEN": "",
        "WHATSAPP_ACCESS_TOKEN": "", "WHATSAPP_PHONE_NUMBER_ID": "", "WHATSAPP_WABA_ID": "",
        "CRM_SMTP_HOST": "", "CRM_SMTP_USERNAME": "", "CRM_SMTP_PASSWORD": "", "CRM_EMAIL_FROM": "",
        **(variaveis or {}),
    }))
    with patch("dotenv.load_dotenv", return_value=False):
        import autenticacao as auth
        import chat_store
        import database
        import main
    for nome in ("engine", "SessionLocal"):
        stack.enter_context(patch.object(database, nome, None))
    stack.enter_context(patch.dict(os.environ, {
        "CRM_ADMIN_EMAIL": EMAIL_ADMIN,
        "CRM_ADMIN_PASSWORD_HASH": auth.criar_hash(SecretStr(SENHA_ADMIN)),
    }))
    chat_store.sessoes_principais.cache_clear()
    stack.callback(chat_store.sessoes_principais.cache_clear)
    database.init_storage()
    cliente = stack.enter_context(TestClient(main.app, base_url=ORIGEM))
    return cliente, chat_store, main.app
