"""Tests du client Python : réponses simulées, aucun appel réseau."""

import base64
import json

import pytest
import requests

import client
from client import (
    AuthenticationError,
    ConfigurationError,
    ForbiddenError,
    InvalidInputError,
    QuotaExceededError,
    ServerUnreachableError,
    TranslatorClient,
    TranslatorError,
    UpstreamError,
)


class FakeResponse:
    def __init__(self, status_code, body=None, raw=None):
        self.status_code = status_code
        self._body = body
        self._raw = raw

    def json(self):
        if self._raw is not None:
            return json.loads(self._raw)  # lève ValueError si ce n'est pas du JSON
        if self._body is None:
            raise ValueError("pas de corps")
        return self._body


class FakeSession:
    """Remplace requests.Session : enregistre la requête et renvoie une réponse préparée (ou lève une exception)."""

    def __init__(self, outcome):
        self.outcome = outcome
        self.auth = None
        self.calls = []

    def post(self, url, **kwargs):
        self.calls.append({"url": url, **kwargs})
        if isinstance(self.outcome, Exception):
            raise self.outcome
        return self.outcome


OK_BODY = {"translation": "صباح الخير", "model": "mock-darija", "durationMs": 300, "cached": False}


def error_body(status, error, message):
    return {"status": status, "error": error, "message": message}


def make_client(outcome, url="http://localhost:9080/"):
    session = FakeSession(outcome)
    return TranslatorClient(url, "alice", "secret", session=session), session


# --------------------------------------------------------------------------- succès


def test_translate_success_returns_translation():
    c, _ = make_client(FakeResponse(200, OK_BODY))
    result = c.translate("Good morning")
    assert result.translation == "صباح الخير"
    assert result.model == "mock-darija"
    assert result.duration_ms == 300
    assert result.cached is False


def test_translate_sends_basic_auth_url_and_json_body():
    c, session = make_client(FakeResponse(200, OK_BODY))
    c.translate("  Good morning  ", source_language="en")
    call = session.calls[0]
    assert call["url"] == "http://localhost:9080/api/translate"  # slash final retiré
    assert call["json"] == {"text": "Good morning", "sourceLanguage": "en"}
    assert call["timeout"] == client.DEFAULT_TIMEOUT
    assert session.auth == ("alice", "secret")


def test_basic_auth_header_built_by_requests():
    # Vérifie avec le vrai requests que l'en-tête envoyé est bien « Basic base64(user:pwd) ».
    prepared = requests.Request("POST", "http://x/api/translate", auth=("alice", "secret")).prepare()
    expected = "Basic " + base64.b64encode(b"alice:secret").decode()
    assert prepared.headers["Authorization"] == expected


def test_source_language_omitted_when_none():
    c, session = make_client(FakeResponse(200, OK_BODY))
    c.translate("Hello")
    assert session.calls[0]["json"] == {"text": "Hello"}


def test_cached_flag():
    c, _ = make_client(FakeResponse(200, {**OK_BODY, "cached": True}))
    assert c.translate("Hello").cached is True


# --------------------------------------------------------------------------- erreurs HTTP


@pytest.mark.parametrize(
    "status, error, exc_type, fragment",
    [
        (401, "UNAUTHORIZED", AuthenticationError, "mot de passe incorrect"),
        (403, "FORBIDDEN", ForbiddenError, "translator"),
        (429, "LLM_QUOTA_EXCEEDED", QuotaExceededError, "Quota"),
        (502, "LLM_ERROR", UpstreamError, "502"),
        (503, "LLM_NOT_CONFIGURED", UpstreamError, "503"),
        (400, "INVALID_INPUT", InvalidInputError, "refusée"),
        (500, "INTERNAL_ERROR", TranslatorError, "HTTP 500"),
    ],
)
def test_http_errors_are_mapped(status, error, exc_type, fragment):
    c, _ = make_client(FakeResponse(status, error_body(status, error, "détail serveur")))
    with pytest.raises(exc_type) as info:
        c.translate("Hello")
    assert fragment in str(info.value)
    assert info.value.status == status
    assert info.value.code == error


def test_quota_error_includes_server_message():
    body = error_body(429, "LLM_QUOTA_EXCEEDED", "Réessayez dans 42 s")
    c, _ = make_client(FakeResponse(429, body))
    with pytest.raises(QuotaExceededError, match="Réessayez dans 42 s"):
        c.translate("Hello")


def test_error_without_json_body():
    c, _ = make_client(FakeResponse(502, raw="<html>Bad Gateway</html>"))
    with pytest.raises(UpstreamError):
        c.translate("Hello")


def test_success_status_with_unexpected_body():
    c, _ = make_client(FakeResponse(200, raw="pas du json"))
    with pytest.raises(TranslatorError, match="Réponse inattendue"):
        c.translate("Hello")


# --------------------------------------------------------------------------- réseau


def test_connection_error_means_server_unreachable():
    c, _ = make_client(requests.ConnectionError("refused"))
    with pytest.raises(ServerUnreachableError, match="Impossible de joindre"):
        c.translate("Hello")


def test_timeout_means_server_unreachable():
    c, _ = make_client(requests.Timeout("slow"))
    with pytest.raises(ServerUnreachableError, match="n'a pas répondu"):
        c.translate("Hello")


# --------------------------------------------------------------------------- validation et configuration


@pytest.mark.parametrize("text", ["", "   ", None])
def test_empty_text_rejected_without_request(text):
    c, session = make_client(FakeResponse(200, OK_BODY))
    with pytest.raises(InvalidInputError):
        c.translate(text)
    assert session.calls == []


def test_too_long_text_rejected_without_request():
    c, session = make_client(FakeResponse(200, OK_BODY))
    with pytest.raises(InvalidInputError, match="2000"):
        c.translate("a" * 2001)
    assert session.calls == []


def test_missing_credentials():
    with pytest.raises(ConfigurationError):
        TranslatorClient("http://localhost:9080", "", "", session=FakeSession(None))


def test_from_env_reads_variables_and_default_url():
    session = FakeSession(None)
    c = TranslatorClient.from_env({"TRANSLATOR_USERNAME": "bob", "TRANSLATOR_PASSWORD": "pw"}, session=session)
    assert c.base_url == client.DEFAULT_URL
    assert session.auth == ("bob", "pw")

    c = TranslatorClient.from_env(
        {"TRANSLATOR_URL": "https://srv:9443/", "TRANSLATOR_USERNAME": "a", "TRANSLATOR_PASSWORD": "b"},
        session=FakeSession(None),
    )
    assert c.base_url == "https://srv:9443"


# --------------------------------------------------------------------------- ligne de commande


ENV = {"TRANSLATOR_USERNAME": "alice", "TRANSLATOR_PASSWORD": "secret"}


@pytest.fixture
def fake_session(monkeypatch):
    """Remplace requests.Session dans le module client, pour tester main()."""
    holder = {}

    def install(outcome):
        session = FakeSession(outcome)
        holder["session"] = session
        monkeypatch.setattr(client.requests, "Session", lambda: session)
        return session

    return install


def test_cli_prints_translation(fake_session, capsys):
    session = fake_session(FakeResponse(200, OK_BODY))
    code = client.main(["Good", "morning", "--source", "en"], env=ENV)
    assert code == 0
    assert capsys.readouterr().out.strip() == "صباح الخير"
    assert session.calls[0]["json"] == {"text": "Good morning", "sourceLanguage": "en"}


def test_cli_json_output(fake_session, capsys):
    fake_session(FakeResponse(200, OK_BODY))
    assert client.main(["Good morning", "--json"], env=ENV) == 0
    out = json.loads(capsys.readouterr().out)
    assert out == {"translation": "صباح الخير", "model": "mock-darija", "duration_ms": 300, "cached": False}


def test_cli_auth_error_exit_code(fake_session, capsys):
    fake_session(FakeResponse(401, error_body(401, "UNAUTHORIZED", "x")))
    assert client.main(["Hello"], env=ENV) == AuthenticationError.exit_code
    captured = capsys.readouterr()
    assert captured.out == ""
    assert "Erreur : Authentification refusée" in captured.err


def test_cli_unreachable_exit_code(fake_session, capsys):
    fake_session(requests.ConnectionError("refused"))
    assert client.main(["Hello"], env=ENV) == ServerUnreachableError.exit_code
    assert "Impossible de joindre" in capsys.readouterr().err


def test_cli_missing_credentials(capsys):
    assert client.main(["Hello"], env={}) == ConfigurationError.exit_code
    assert "TRANSLATOR_USERNAME" in capsys.readouterr().err
