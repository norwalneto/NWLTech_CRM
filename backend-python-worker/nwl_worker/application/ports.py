"""Portas de saída para os provedores, injetadas nos casos de uso."""
from typing import Any, Protocol


class SearchGateway(Protocol):
    def __call__(self, payload: dict[str, Any], token: str) -> Any: ...


class OpenAIGateway(Protocol):
    def __call__(self, payload: dict[str, Any], api_key: str) -> Any: ...
