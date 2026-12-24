"""Contratos Java -> worker, sem modelo de persistência."""
from typing import Any, Literal
from pydantic import BaseModel, ConfigDict, Field, SecretStr, field_validator, model_validator
import json
import re
import unicodedata


def clip_java_text(value: str, limit: int) -> str:
    """Truncate without splitting surrogate pairs, using Java String length units."""
    units = 0
    result = []
    for char in value:
        code = ord(char)
        if 0xD800 <= code <= 0xDFFF:
            # Normalize malformed upstream output instead of emitting a lone surrogate.
            char, code = "\ufffd", 0xFFFD
        width = 2 if code > 0xFFFF else 1
        if units + width > limit:
            break
        result.append(char)
        units += width
    return "".join(result)


class InternalModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class SearchRequest(InternalModel):
    nicho: str = Field(min_length=1, max_length=120)
    cidade: str = Field(default="", max_length=120)
    estado: str = Field(default="", max_length=120)
    raio_km: int = Field(default=15, ge=1, le=100)
    max_resultados: int = Field(default=20, ge=1, le=80)
    apenas_sem_site: bool = False
    api_key: SecretStr | None = None
    api_key_override: SecretStr | None = None

    @field_validator("cidade", "estado", mode="before")
    @classmethod
    def optional_location(cls, value):
        return "" if value is None else value

    @field_validator("api_key", "api_key_override")
    @classmethod
    def valid_secret(cls, value):
        if value is not None:
            secret = value.get_secret_value()
            if len(secret) > 1024 or any(ord(char) < 32 for char in secret):
                raise ValueError("Credencial inválida.")
        return value

    @model_validator(mode="after")
    def valid_location(self):
        if not (self.cidade or self.estado):
            raise ValueError("Informe cidade ou estado.")
        if self.api_key and self.api_key_override:
            raise ValueError("Informe somente uma credencial.")
        return self


class Message(InternalModel):
    direcao: Literal["received", "sent"]
    tipo: str = Field(default="text", min_length=1, max_length=80)
    texto: str = Field(default="", max_length=1600)


class Material(InternalModel):
    nome: str = Field(min_length=1, max_length=120)
    conteudo: str = Field(min_length=1, max_length=131072)

    @field_validator("nome", mode="before")
    @classmethod
    def safe_name(cls, name):
        if not isinstance(name, str):
            return name
        name = unicodedata.normalize("NFC", name.strip())
        if len(name) <= (4 if name.casefold().endswith(".txt") else 3) or not name.casefold().endswith((".md", ".txt")) or any(
            c in "/\\" or unicodedata.category(c) in {"Cc", "Cf", "Zl", "Zp"} for c in name
        ):
            raise ValueError("Nome de material inválido.")
        return name

    @field_validator("conteudo", mode="before")
    @classmethod
    def readable_material(cls, text):
        if not isinstance(text, str):
            return text
        utf8_size = len(text.encode("utf-8"))
        # O Java valida 128 KiB do arquivo original (UTF-8 ou UTF-16 com BOM).
        # A conversão UTF-16 -> UTF-8 pode aumentar o tamanho do texto enviado.
        if utf8_size > 131072 and len(text.encode("utf-16-le")) + 2 > 131072:
            raise ValueError("Material excede o limite de um arquivo original de 128 KiB.")
        text = text.removeprefix("\ufeff").replace("\r\n", "\n").replace("\r", "\n").strip()
        if not text or re.search(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f-\x9f]", text):
            raise ValueError("Material de texto inválido.")
        return text


class AnalyzeRequest(InternalModel):
    api_key: SecretStr | None = None
    modelo: str = Field(default="gpt-5-mini", pattern=r"^[A-Za-z0-9._:-]{1,100}$")
    instrucoes: str = Field(default="", max_length=5000)
    conhecimento: str = Field(default="", max_length=20000)
    exemplos: str = Field(default="", max_length=10000)
    mensagens: list[Message] = Field(default_factory=list, max_length=14)
    materiais: list[Material] = Field(default_factory=list, max_length=12)
    modo: Literal["atendimento", "insight"] = "atendimento"
    contexto: dict[str, Any] = Field(default_factory=dict)

    @field_validator("api_key")
    @classmethod
    def valid_secret(cls, value):
        if value is not None:
            secret = value.get_secret_value()
            if len(secret) > 1024 or any(ord(char) < 32 for char in secret):
                raise ValueError("Credencial inválida.")
        return value

    @field_validator("mensagens", mode="before")
    @classmethod
    def recent_message_fields(cls, value):
        if not isinstance(value, list):
            return value
        # Java envia as últimas mensagens com metadados do registro. O modelo
        # recebe apenas os três campos de conteúdo e no máximo 1600 caracteres.
        recent = []
        for row in value[-14:]:
            if not isinstance(row, dict):
                recent.append(row)
                continue
            text = row.get("texto")
            recent.append({
                "direcao": row.get("direcao"),
                "tipo": row.get("tipo") or "text",
                "texto": text.strip()[:1600] if isinstance(text, str) else ("" if text is None else text),
            })
        return recent

    @field_validator("contexto")
    @classmethod
    def limited_context(cls, value: dict[str, Any]) -> dict[str, Any]:
        if len(json.dumps(value, ensure_ascii=False, allow_nan=False)) > 262144:
            raise ValueError("Contexto comercial excede o limite.")
        return value


Priority = Literal["BAIXA", "MEDIA", "ALTA", "URGENTE", "NAO_DEFINIDA"]


class LeadSuggestion(InternalModel):
    nome: str = Field(default="", max_length=255)
    necessidade: str = Field(default="", max_length=1200)


class ModelSuggestion(InternalModel):
    resposta: str = Field(max_length=3500)
    transferir: bool = Field(strict=True)
    resumo: str = Field(max_length=2500)
    prioridade: Priority
    proxima_acao: str = Field(max_length=1200)
    dados_lead: LeadSuggestion


class AnalyzeResponse(ModelSuggestion):
    materiais_consultados: list[str] = Field(default_factory=list, max_length=4)





