// Appels au service REST Darija Translator (POST /api/translate, GET /api/health).

import { loadSettings, originPattern } from "./settings.js";

const TIMEOUT_MS = 35000; // un peu plus que le délai max d'un appel à Gemini côté serveur (30 s)
export const MAX_LENGTH = 2000;

/** Erreur affichable telle quelle. `needsOptions` : l'utilisateur doit corriger la page d'options. */
export class ApiError extends Error {
  constructor(message, { status = 0, code = "", needsOptions = false } = {}) {
    super(message);
    this.status = status;
    this.code = code;
    this.needsOptions = needsOptions;
  }
}

/** En-tête Basic ; encode d'abord en UTF-8 pour accepter les caractères non ASCII. */
function basicAuth(username, password) {
  const bytes = new TextEncoder().encode(`${username}:${password}`);
  let binary = "";
  bytes.forEach((b) => (binary += String.fromCharCode(b)));
  return "Basic " + btoa(binary);
}

async function ensureHostPermission(serverUrl) {
  const granted = await chrome.permissions.contains({ origins: [originPattern(serverUrl)] });
  if (!granted) {
    throw new ApiError(
      `L'extension n'a pas l'autorisation d'accéder à ${new URL(serverUrl).origin}. ` +
        "Ouvrez les options et enregistrez l'URL pour l'autoriser.",
      { needsOptions: true }
    );
  }
}

async function request(serverUrl, path, options = {}) {
  await ensureHostPermission(serverUrl);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  let response;
  try {
    response = await fetch(serverUrl + path, {
      ...options,
      credentials: "omit", // pas de cookies ni de boîte de dialogue d'authentification du navigateur
      cache: "no-store",
      signal: controller.signal,
    });
  } catch (err) {
    if (err.name === "AbortError") {
      throw new ApiError("Le serveur met trop de temps à répondre (plus de 35 s). Réessayez.");
    }
    throw new ApiError(
      `Impossible de joindre le serveur ${serverUrl}. Vérifiez qu'il est démarré (mvn liberty:dev) et que l'URL est correcte.`,
      { needsOptions: true }
    );
  } finally {
    clearTimeout(timer);
  }

  let body = null;
  try {
    body = await response.json();
  } catch {
    // corps vide ou non JSON
  }
  if (!response.ok) {
    throw errorFromResponse(response.status, body);
  }
  return body;
}

function errorFromResponse(status, body) {
  const code = body?.error || "";
  const detail = body?.message ? ` (${body.message})` : "";
  switch (status) {
    case 400:
      return new ApiError(`Requête refusée : ${body?.message || "texte invalide"}.`, { status, code });
    case 401:
      return new ApiError("Identifiants incorrects. Vérifiez l'utilisateur et le mot de passe dans les options.", {
        status, code, needsOptions: true,
      });
    case 403:
      return new ApiError("Cet utilisateur n'a pas le rôle « translator » : accès refusé.", {
        status, code, needsOptions: true,
      });
    case 404:
      return new ApiError("Service introuvable à cette adresse : vérifiez l'URL du serveur.", {
        status, code, needsOptions: true,
      });
    case 429:
      return new ApiError(`Quota du modèle de traduction épuisé. Réessayez plus tard${detail}.`, { status, code });
    case 502:
      return new ApiError(`Le modèle de traduction a renvoyé une erreur. Réessayez${detail}.`, { status, code });
    case 503:
      return new ApiError(`Le modèle de traduction n'est pas configuré sur le serveur${detail}.`, { status, code });
    default:
      return new ApiError(`Erreur du serveur (HTTP ${status})${detail}.`, { status, code });
  }
}

function requireCredentials(settings) {
  if (!settings.username || !settings.password) {
    throw new ApiError("Identifiants non configurés. Renseignez-les dans les options de l'extension.", {
      needsOptions: true,
    });
  }
}

/** Traduit `text` en darija. Renvoie { translation, model, durationMs, cached }. */
export async function translate(text, sourceLanguage, settings) {
  settings = settings || (await loadSettings());
  requireCredentials(settings);
  const payload = { text };
  if (sourceLanguage) payload.sourceLanguage = sourceLanguage;
  return request(settings.serverUrl, "/api/translate", {
    method: "POST",
    headers: {
      Authorization: basicAuth(settings.username, settings.password),
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify(payload),
  });
}

/**
 * Vérifie le serveur (GET /api/health) puis les identifiants (une petite traduction).
 * Renvoie { health, result }.
 */
export async function checkConnection(settings) {
  const health = await request(settings.serverUrl, "/api/health", { headers: { Accept: "application/json" } });
  requireCredentials(settings);
  const result = await translate("Hello", "en", settings);
  return { health, result };
}
