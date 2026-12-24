"""Railway readiness and configuration, without service mutations or external calls."""
from unittest.mock import Mock, MagicMock
import pytest
import requests
from fastapi.testclient import TestClient
from nwl_worker import __main__ as entry
from nwl_worker.infrastructure.configuration import runtime_settings, worker_token_configured
from nwl_worker.interfaces.http import app

TOKEN = "TEST-ONLY-WORKER-SERVICE-TOKEN-LOCAL"
AUTH = {"Authorization": f"Bearer {TOKEN}"}


@pytest.fixture(autouse=True)
def isolated_environment(monkeypatch):
    for name in ("CRM_V2_WORKER_RUNTIME", "PORT", "RAILWAY_ENVIRONMENT_ID", "RAILWAY_PRIVATE_DOMAIN",
                 "RAILWAY_PUBLIC_DOMAIN", "RAILWAY_TCP_PROXY_DOMAIN", "CRM_V2_APIFY_TOKEN",
                 "APIFY_API_TOKEN", "APIFY_TOKEN", "OPENAI_API_KEY"):
        monkeypatch.delenv(name, raising=False)
    monkeypatch.setenv("CRM_V2_WORKER_TOKEN", TOKEN)
    monkeypatch.setenv("CRM_V2_ENABLE_PAID_SEARCH", "false")
    monkeypatch.setenv("CRM_V2_ENABLE_OPENAI", "false")
    monkeypatch.setattr(requests, "post", Mock(side_effect=AssertionError("Chamada externa proibida no teste.")))


def railway_mode(monkeypatch):
    monkeypatch.setenv("CRM_V2_WORKER_RUNTIME", "railway")
    monkeypatch.setenv("RAILWAY_ENVIRONMENT_ID", "fake-staging-environment-id")
    monkeypatch.setenv("RAILWAY_PRIVATE_DOMAIN", "nwltech-crm-worker.railway.internal")
    monkeypatch.setenv("PORT", "8091")


def test_local_default_ignores_port_and_railway_variables(monkeypatch):
    monkeypatch.setenv("PORT", "12345")
    monkeypatch.setenv("RAILWAY_ENVIRONMENT_ID", "fake-id")
    monkeypatch.setenv("RAILWAY_PRIVATE_DOMAIN", "worker.railway.internal")
    settings = runtime_settings()
    assert (settings.mode, settings.host, settings.port) == ("local", "127.0.0.1", 8091)
    runner = Mock()
    monkeypatch.setattr(entry.uvicorn, "run", runner)
    entry.main()
    assert runner.call_args.kwargs["host"] == "127.0.0.1"
    assert runner.call_args.kwargs["port"] == 8091


def test_railway_runtime_uses_explicit_dual_stack_socket(monkeypatch):
    railway_mode(monkeypatch)
    monkeypatch.setenv("PORT", "32123")
    settings = runtime_settings()
    assert (settings.mode, settings.host, settings.port) == ("railway", "::", 32123)
    listener = MagicMock()
    maker = Mock(return_value=listener)
    monkeypatch.setattr(entry.socket, "create_server", maker)
    config = Mock()
    monkeypatch.setattr(entry.uvicorn, "Config", Mock(return_value=config))
    server = Mock()
    monkeypatch.setattr(entry.uvicorn, "Server", Mock(return_value=server))
    entry.main()
    maker.assert_called_once_with(("::", 32123), family=entry.socket.AF_INET6, dualstack_ipv6=True)
    server.run.assert_called_once_with(sockets=[listener])


@pytest.mark.parametrize("name,value", [
    ("RAILWAY_ENVIRONMENT_ID", ""), ("RAILWAY_PRIVATE_DOMAIN", "example.invalid"),
    ("RAILWAY_PUBLIC_DOMAIN", "worker.example.invalid"), ("RAILWAY_TCP_PROXY_DOMAIN", "tcp.example.invalid"),
    ("PORT", ""), ("PORT", "0"), ("PORT", "65536"), ("PORT", "unchecked"),
])
def test_railway_invalid_config_fails_closed(monkeypatch, name, value):
    railway_mode(monkeypatch)
    monkeypatch.setenv(name, value)
    assert worker_token_configured()
    with pytest.raises(ValueError):
        runtime_settings()
    with pytest.raises(SystemExit):
        entry.main()
    with TestClient(app) as client:
        ready = client.get("/readyz")
        assert client.get("/internal/health", headers=AUTH).status_code == 503
    assert ready.status_code == 503 and ready.content == b""


def test_unknown_runtime_fails_and_token_required(monkeypatch):
    monkeypatch.setenv("CRM_V2_WORKER_RUNTIME", "public")
    with pytest.raises(SystemExit):
        entry.main()
    monkeypatch.setenv("CRM_V2_WORKER_RUNTIME", "local")
    monkeypatch.setenv("CRM_V2_WORKER_TOKEN", "invalido")
    with pytest.raises(SystemExit):
        entry.main()


def test_railway_readiness_has_no_data_and_all_internal_routes_need_token(monkeypatch):
    railway_mode(monkeypatch)
    with TestClient(app) as client:
        for method in (client.get, client.head):
            response = method("/readyz")
            assert response.status_code == 204 and response.content == b""
            assert response.headers["cache-control"] == "no-store"
        assert client.get("/internal/health").status_code == 401
        assert client.post("/internal/search", json={"nicho":"teste","estado":"PE"}).status_code == 401
        assert client.post("/internal/ai/analyze", json={"modo":"insight"}).status_code == 401
        assert client.post("/readyz").status_code == 401
        assert client.get("/readyz/extra").status_code == 401
        assert client.get("/internal/health", headers=AUTH).json() == {
            "status":"ok", "buscador_habilitado":False, "openai_habilitada":False}
        monkeypatch.delenv("CRM_V2_WORKER_TOKEN")
        unavailable = client.get("/readyz")
        assert unavailable.status_code == 503 and unavailable.content == b""
        assert client.get("/internal/health").status_code == 503
    requests.post.assert_not_called()


def test_local_does_not_open_unauthenticated_readiness():
    with TestClient(app) as client:
        assert client.get("/readyz").status_code == 401
        assert client.get("/internal/health", headers=AUTH).status_code == 200
    requests.post.assert_not_called()
