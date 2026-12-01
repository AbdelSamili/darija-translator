// Appels au service REST Darija Translator : POST /api/translate (Basic) et GET /api/health.

const TIMEOUT_MS = 35000; // un peu plus que le délai max d'un appel à Gemini côté serveur (30 s)
export const MAX_LENGTH = 2000;

/** Erreur affichable telle quelle. `needsSettings` : l'utilisateur doit corriger l'écran Réglages. */
export class ApiError extends Error {
  constructor(message, { status = 0, code = "", needsSettings = false } = {}) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.needsSettings = needsSettings;
  }
}

const B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

function utf8Bytes(str) {
  return Array.from(new TextEncoder().encode(str));
}

function base64(bytes) {
  let out = "";
  for (let i = 0; i < bytes.length; i += 3) {
    const a = bytes[i];
    const b = bytes[i + 1] ?? 0;
    const c = bytes[i + 2] ?? 0;
    const n = (a << 16) | (b << 8) | c;
    out += B64[(n >> 18) & 63] + B64[(n >> 12) & 63];
    out += i + 1 < bytes.length ? B64[(n >> 6) & 63] : "=";
    out += i + 2 < bytes.length ? B64[n & 63] : "=";
  }
  return out;
}

/** En-tête Basic ; utilisateur:mot de passe encodé en UTF-8 (caractères non ASCII acceptés). */
export function basicAuth(username, password) {
  return "Basic " + base64(utf8Bytes(`${username}:${password}`));
}

async function request(serverUrl, path, options = {}, { timeoutMs = TIMEOUT_MS } = {}) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  let response;
  try {
    response = await fetch(serverUrl + path, { ...options, signal: controller.signal });
  } catch (err) {
    if (err?.name === "AbortError") {
      throw new ApiError(
        `Le serveur met trop de temps à répondre (plus de ${Math.round(timeoutMs / 1000)} s). Réessayez.`
      );
    }
    throw new ApiError(
      `Impossible de joindre le serveur ${serverUrl}. Vérifiez que le téléphone et le PC sont sur le même Wi-Fi, ` +
        "que l'URL contient l'IP du PC (pas localhost), que le serveur est démarré et que le pare-feu " +
        "Windows laisse passer le port.",
      { needsSettings: true }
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

export function errorFromResponse(status, body) {
  const code = body?.error || "";
  const detail = body?.message ? ` (${body.message})` : "";
  switch (status) {
    case 400:
      return new ApiError(`Requête refusée : ${body?.message || "texte invalide"}.`, { status, code });
    case 401:
      return new ApiError("Identifiants incorrects. Vérifiez l'utilisateur et le mot de passe dans les réglages.", {
        status, code, needsSettings: true,
      });
    case 403:
      return new ApiError("Cet utilisateur n'a pas le rôle « translator » : accès refusé.", {
        status, code, needsSettings: true,
      });
    case 404:
      return new ApiError("Service introuvable à cette adresse : vérifiez l'URL du serveur.", {
        status, code, needsSettings: true,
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
    throw new ApiError("Identifiants non configurés. Renseignez-les dans les réglages.", { needsSettings: true });
  }
}

/** Traduit `text` en darija. Renvoie { translation, model, durationMs, cached }. */
export async function translate(text, settings, options) {
  requireCredentials(settings);
  const trimmed = (text || "").trim();
  if (!trimmed) throw new ApiError("Saisissez un texte à traduire.");
  if (trimmed.length > MAX_LENGTH) {
    throw new ApiError(`Texte trop long : ${trimmed.length} caractères (maximum ${MAX_LENGTH}).`);
  }
  return request(
    settings.serverUrl,
    "/api/translate",
    {
      method: "POST",
      headers: {
        Authorization: basicAuth(settings.username, settings.password),
        "Content-Type": "application/json",
        Accept: "application/json",
      },
      body: JSON.stringify({ text: trimmed }),
    },
    options
  );
}

/** Vérifie le serveur (GET /api/health) puis les identifiants (petite traduction). Renvoie { health, result }. */
export async function checkConnection(settings) {
  const health = await request(settings.serverUrl, "/api/health", { headers: { Accept: "application/json" } });
  const result = await translate("Hello", settings);
  return { health, result };
}
