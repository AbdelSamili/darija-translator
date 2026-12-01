import { loadSettings, saveSettings, normalizeServerUrl, originPattern, DEFAULT_SERVER_URL } from "./lib/settings.js";
import { checkConnection } from "./lib/api.js";

const $ = (id) => document.getElementById(id);
const form = $("form");
const urlEl = $("server-url");
const userEl = $("username");
const passEl = $("password");
const saveBtn = $("save");
const testBtn = $("test");
const spinner = $("spinner");
const statusEl = $("status");

let savedServerUrl = DEFAULT_SERVER_URL;

function showStatus(kind, message) {
  statusEl.className = `notice ${kind}`;
  statusEl.textContent = message;
  statusEl.hidden = false;
}

/** Lit le formulaire ; lève une Error lisible si un champ est invalide. */
function readForm() {
  const serverUrl = normalizeServerUrl(urlEl.value);
  const username = userEl.value.trim();
  const password = passEl.value;
  if (!username) throw new Error("Renseignez l'utilisateur.");
  if (!password) throw new Error("Renseignez le mot de passe.");
  return { serverUrl, username, password };
}

/**
 * Demande l'accès à l'origine du serveur. Doit être appelée tout de suite dans le gestionnaire du clic
 * (geste utilisateur), avant tout await. L'origine par défaut est déjà autorisée par le manifeste.
 */
function requestHostPermission(serverUrl) {
  return chrome.permissions.request({ origins: [originPattern(serverUrl)] });
}

form.addEventListener("submit", async (event) => {
  event.preventDefault();
  let settings;
  try {
    settings = readForm();
  } catch (err) {
    showStatus("error", err.message);
    return;
  }
  const permission = requestHostPermission(settings.serverUrl);
  saveBtn.disabled = true;
  try {
    if (!(await permission)) {
      showStatus("error", `Autorisation refusée pour ${new URL(settings.serverUrl).origin} : rien n'a été enregistré.`);
      return;
    }
    await saveSettings(settings);
    // Retirer l'accès à l'ancien serveur s'il n'est plus utilisé (l'origine par défaut est fixe).
    const oldPattern = originPattern(savedServerUrl);
    if (oldPattern !== originPattern(settings.serverUrl) && oldPattern !== originPattern(DEFAULT_SERVER_URL)) {
      await chrome.permissions.remove({ origins: [oldPattern] }).catch(() => {});
    }
    savedServerUrl = settings.serverUrl;
    urlEl.value = settings.serverUrl;
    showStatus("ok", "Réglages enregistrés.");
  } catch (err) {
    showStatus("error", err.message);
  } finally {
    saveBtn.disabled = false;
  }
});

testBtn.addEventListener("click", async () => {
  let settings;
  try {
    settings = readForm();
  } catch (err) {
    showStatus("error", err.message);
    return;
  }
  const permission = requestHostPermission(settings.serverUrl);
  testBtn.disabled = true;
  spinner.hidden = false;
  statusEl.hidden = true;
  try {
    if (!(await permission)) {
      showStatus("error", `Autorisation refusée pour ${new URL(settings.serverUrl).origin}.`);
      return;
    }
    const { health, result } = await checkConnection(settings);
    showStatus(
      "ok",
      `Connexion OK — serveur ${health.status}, fournisseur ${health.provider} (${health.model}), ` +
        `utilisateur ${settings.username} authentifié. Test : « Hello » → ${result.translation}`
    );
  } catch (err) {
    showStatus("error", err.message);
  } finally {
    testBtn.disabled = false;
    spinner.hidden = true;
  }
});

loadSettings().then((s) => {
  savedServerUrl = s.serverUrl;
  urlEl.value = s.serverUrl;
  userEl.value = s.username;
  passEl.value = s.password;
});
