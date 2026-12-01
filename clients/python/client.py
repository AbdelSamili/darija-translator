"""Client Python du service REST Darija Translator.

Utilisation en bibliothèque :

    from client import TranslatorClient
    client = TranslatorClient.from_env()
    print(client.translate("Hello, how are you?").translation)

Utilisation en ligne de commande :

    python client.py "Hello, how are you?"

Configuration par variables d'environnement : TRANSLATOR_URL (défaut http://localhost:9080),
TRANSLATOR_USERNAME, TRANSLATOR_PASSWORD.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from dataclasses import asdict, dataclass

import requests

DEFAULT_URL = "http://localhost:9080"
MAX_LENGTH = 2000
DEFAULT_TIMEOUT = 35  # secondes : un peu plus que le délai max d'un appel à Gemini côté serveur (30 s)


# --------------------------------------------------------------------------- erreurs


class TranslatorError(Exception):
    """Erreur du client ; le message est lisible tel quel."""

    exit_code = 1

    def __init__(self, message: str, status: int | None = None, code: str | None = None):
        super().__init__(message)
        self.status = status
        self.code = code


class ConfigurationError(TranslatorError):
    exit_code = 2


class InvalidInputError(TranslatorError):
    exit_code = 2


class ServerUnreachableError(TranslatorError):
    exit_code = 3


class AuthenticationError(TranslatorError):
    exit_code = 4


class ForbiddenError(TranslatorError):
    exit_code = 4


class QuotaExceededError(TranslatorError):
    exit_code = 5


class UpstreamError(TranslatorError):
    exit_code = 6


# --------------------------------------------------------------------------- client


@dataclass(frozen=True)
class Translation:
    translation: str
    model: str
    duration_ms: int
    cached: bool


class TranslatorClient:
    """Appelle POST /api/translate avec l'authentification Basic."""

    def __init__(
        self,
        base_url: str,
        username: str,
        password: str,
        timeout: float = DEFAULT_TIMEOUT,
        session: requests.Session | None = None,
    ):
        if not username or not password:
            raise ConfigurationError(
                "Identifiants manquants : définissez TRANSLATOR_USERNAME et TRANSLATOR_PASSWORD."
            )
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout
        self.session = session or requests.Session()
        self.session.auth = (username, password)  # requests construit l'en-tête Authorization: Basic ...

    @classmethod
    def from_env(cls, env: dict | None = None, **kwargs) -> "TranslatorClient":
        env = os.environ if env is None else env
        return cls(
            env.get("TRANSLATOR_URL") or DEFAULT_URL,
            env.get("TRANSLATOR_USERNAME", ""),
            env.get("TRANSLATOR_PASSWORD", ""),
            **kwargs,
        )

    def translate(self, text: str, source_language: str | None = None) -> Translation:
        text = (text or "").strip()
        if not text:
            raise InvalidInputError("Le texte à traduire est vide.")
        if len(text) > MAX_LENGTH:
            raise InvalidInputError(f"Le texte dépasse {MAX_LENGTH} caractères ({len(text)}).")

        payload = {"text": text}
        if source_language:
            payload["sourceLanguage"] = source_language

        url = f"{self.base_url}/api/translate"
        try:
            response = self.session.post(
                url, json=payload, headers={"Accept": "application/json"}, timeout=self.timeout
            )
        except requests.Timeout as exc:
            raise ServerUnreachableError(
                f"Le serveur {self.base_url} n'a pas répondu dans les {self.timeout:g} s."
            ) from exc
        except requests.ConnectionError as exc:
            raise ServerUnreachableError(
                f"Impossible de joindre le serveur {self.base_url}. "
                "Vérifiez qu'il est démarré (mvn liberty:dev) et que TRANSLATOR_URL est correcte."
            ) from exc

        try:
            body = response.json()
        except ValueError:
            body = None

        if response.status_code != 200:
            raise _error_from_response(response.status_code, body)
        if not isinstance(body, dict) or "translation" not in body:
            raise TranslatorError("Réponse inattendue du serveur (JSON sans champ « translation »).")

        return Translation(
            translation=body["translation"],
            model=body.get("model", ""),
            duration_ms=int(body.get("durationMs", 0)),
            cached=bool(body.get("cached", False)),
        )


def _error_from_response(status: int, body) -> TranslatorError:
    code = body.get("error") if isinstance(body, dict) else None
    server_message = body.get("message") if isinstance(body, dict) else None
    detail = f" Détail du serveur : {server_message}" if server_message else ""

    if status == 400:
        return InvalidInputError(f"Requête refusée par le serveur.{detail}", status, code)
    if status == 401:
        return AuthenticationError(
            "Authentification refusée (401) : utilisateur ou mot de passe incorrect.", status, code
        )
    if status == 403:
        return ForbiddenError(
            "Accès refusé (403) : cet utilisateur n'a pas le rôle « translator ».", status, code
        )
    if status == 429:
        return QuotaExceededError(
            f"Quota du modèle de traduction épuisé (429). Réessayez plus tard.{detail}", status, code
        )
    if status == 502:
        return UpstreamError(
            f"Le modèle de traduction a renvoyé une erreur (502). Réessayez.{detail}", status, code
        )
    if status == 503:
        return UpstreamError(
            f"Le modèle de traduction n'est pas disponible sur le serveur (503).{detail}", status, code
        )
    return TranslatorError(f"Erreur du serveur (HTTP {status}).{detail}", status, code)


# --------------------------------------------------------------------------- ligne de commande


def main(argv: list[str] | None = None, env: dict | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Traduit un texte en darija via le service Darija Translator.",
        epilog="Variables : TRANSLATOR_URL, TRANSLATOR_USERNAME, TRANSLATOR_PASSWORD.",
    )
    parser.add_argument("text", nargs="*", help="texte à traduire (lu sur l'entrée standard s'il est absent)")
    parser.add_argument("-s", "--source", help="langue source (ex. en, fr) ; détection auto si absente")
    parser.add_argument("--json", action="store_true", help="affiche la réponse complète en JSON")
    args = parser.parse_args(argv)

    for stream in (sys.stdout, sys.stderr):  # arabe lisible dans la console Windows
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")

    text = " ".join(args.text) if args.text else sys.stdin.read()

    try:
        result = TranslatorClient.from_env(env).translate(text, args.source)
    except TranslatorError as exc:
        print(f"Erreur : {exc}", file=sys.stderr)
        return exc.exit_code

    if args.json:
        print(json.dumps(asdict(result), ensure_ascii=False, indent=2))
    else:
        print(result.translation)
    return 0


if __name__ == "__main__":
    sys.exit(main())
