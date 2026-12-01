// Réglages de l'extension, conservés dans chrome.storage.local.

export const DEFAULT_SERVER_URL = "http://localhost:9080";

const DEFAULTS = { serverUrl: DEFAULT_SERVER_URL, username: "", password: "" };

export async function loadSettings() {
  const stored = await chrome.storage.local.get(DEFAULTS);
  return { ...DEFAULTS, ...stored };
}

export async function saveSettings(settings) {
  await chrome.storage.local.set(settings);
}

/**
 * Valide et normalise une URL de serveur : http(s) uniquement, sans chemin final ni slash.
 * Lève une Error avec un message en français si l'URL est invalide.
 */
export function normalizeServerUrl(raw) {
  const value = (raw || "").trim();
  let url;
  try {
    url = new URL(value);
  } catch {
    throw new Error("URL invalide. Exemple : http://localhost:9080");
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") {
    throw new Error("L'URL doit commencer par http:// ou https://");
  }
  return (url.origin + url.pathname).replace(/\/+$/, "");
}

/** Motif de permission d'hôte pour une URL de serveur (ex. "http://localhost:9080/*"). */
export function originPattern(serverUrl) {
  return new URL(serverUrl).origin + "/*";
}
