import { translate, ApiError, MAX_LENGTH } from "./lib/api.js";

const $ = (id) => document.getElementById(id);
const sourceEl = $("source");
const languageEl = $("source-language");
const translateBtn = $("translate");
const translateLabel = $("translate-label");
const spinner = $("spinner");
const errorEl = $("error");
const resultEl = $("result");
const metaEl = $("meta");
const copyBtn = $("copy");
const counterEl = $("counter");

let lastSelectionId = 0;
let requestSeq = 0;

function updateCounter() {
  const n = sourceEl.value.length;
  counterEl.textContent = `${n} / ${MAX_LENGTH}`;
  counterEl.classList.toggle("over", n > MAX_LENGTH);
}

function showPlaceholder(text) {
  resultEl.replaceChildren();
  const span = document.createElement("span");
  span.className = "placeholder";
  span.dir = "ltr";
  span.lang = "fr";
  span.textContent = text;
  resultEl.append(span);
}

function showError(err) {
  errorEl.replaceChildren(document.createTextNode(err.message || String(err)));
  if (err instanceof ApiError && err.needsOptions) {
    errorEl.append(" ");
    const link = document.createElement("a");
    link.href = "#";
    link.textContent = "Ouvrir les options";
    link.addEventListener("click", openOptions);
    errorEl.append(link);
  }
  errorEl.hidden = false;
}

function setLoading(loading) {
  translateBtn.disabled = loading;
  spinner.hidden = !loading;
  translateLabel.textContent = loading ? "Traduction…" : "Traduire";
  resultEl.classList.toggle("loading", loading);
  resultEl.setAttribute("aria-busy", String(loading));
}

async function runTranslation() {
  const text = sourceEl.value.trim();
  errorEl.hidden = true;
  if (!text) {
    showError(new Error("Saisissez ou sélectionnez un texte à traduire."));
    sourceEl.focus();
    return;
  }
  if (text.length > MAX_LENGTH) {
    showError(new Error(`Le texte dépasse ${MAX_LENGTH} caractères (${text.length}).`));
    return;
  }

  const seq = ++requestSeq;
  setLoading(true);
  copyBtn.disabled = true;
  metaEl.textContent = "";
  showPlaceholder("Traduction en cours…");
  try {
    const res = await translate(text, languageEl.value);
    if (seq !== requestSeq) return; // une traduction plus récente a été lancée
    resultEl.textContent = res.translation;
    copyBtn.disabled = false;
    const parts = [res.model, `${res.durationMs} ms`];
    if (res.cached) parts.push("depuis le cache");
    metaEl.textContent = parts.join(" · ");
  } catch (err) {
    if (seq !== requestSeq) return;
    showPlaceholder("La traduction apparaîtra ici.");
    showError(err);
  } finally {
    if (seq === requestSeq) setLoading(false);
  }
}

async function copyResult() {
  try {
    await navigator.clipboard.writeText(resultEl.textContent);
    copyBtn.textContent = "Copié ✓";
  } catch {
    copyBtn.textContent = "Échec de la copie";
  }
  setTimeout(() => (copyBtn.textContent = "Copier"), 1500);
}

function openOptions(event) {
  event?.preventDefault();
  chrome.runtime.openOptionsPage();
}

/** Texte reçu du menu contextuel : on le copie dans la zone source et on traduit. */
function handleSelection(selection) {
  if (!selection?.text || selection.id === lastSelectionId) return;
  lastSelectionId = selection.id;
  chrome.storage.session.remove("pendingSelection");
  sourceEl.value = selection.text.slice(0, MAX_LENGTH);
  updateCounter();
  runTranslation();
}

// Panneau déjà ouvert : message du service worker.
chrome.runtime.onMessage.addListener((message) => {
  if (message?.type === "translate-selection") handleSelection(message);
});

// Filet de sécurité : le texte peut être écrit en session juste après l'ouverture du panneau.
chrome.storage.session.onChanged.addListener((changes) => {
  if (changes.pendingSelection?.newValue) handleSelection(changes.pendingSelection.newValue);
});

translateBtn.addEventListener("click", runTranslation);
copyBtn.addEventListener("click", copyResult);
$("open-options").addEventListener("click", openOptions);
sourceEl.addEventListener("input", updateCounter);
sourceEl.addEventListener("keydown", (e) => {
  if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) {
    e.preventDefault();
    runTranslation();
  }
});

// Panneau ouvert par le menu contextuel : lire le texte en attente.
chrome.storage.session.get("pendingSelection").then(({ pendingSelection }) => handleSelection(pendingSelection));
updateCounter();
