import { translate, ApiError, MAX_LENGTH } from "./lib/api.js";
import {
  speakArabic,
  stopSpeaking,
  recognitionLang,
  getRecognitionConstructor,
  recognitionErrorMessage,
} from "./lib/speech.js";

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
const speakBtn = $("speak");
const micBtn = $("mic");
const micLabel = $("mic-label");
const hintEl = $("hint");
const DEFAULT_HINT = hintEl.textContent;

let lastSelectionId = 0;
let requestSeq = 0;
let lastTranslation = "";
let speaking = false;
let recognition = null;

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

/** Lance la traduction du texte source ; renvoie true si une traduction a été affichée. */
async function runTranslation() {
  const text = sourceEl.value.trim();
  errorEl.hidden = true;
  if (!text) {
    showError(new Error("Saisissez ou sélectionnez un texte à traduire."));
    sourceEl.focus();
    return false;
  }
  if (text.length > MAX_LENGTH) {
    showError(new Error(`Le texte dépasse ${MAX_LENGTH} caractères (${text.length}).`));
    return false;
  }

  const seq = ++requestSeq;
  setLoading(true);
  copyBtn.disabled = true;
  speakBtn.disabled = true;
  stopReading();
  lastTranslation = "";
  metaEl.textContent = "";
  showPlaceholder("Traduction en cours…");
  try {
    const res = await translate(text, languageEl.value);
    if (seq !== requestSeq) return false; // une traduction plus récente a été lancée
    resultEl.textContent = res.translation;
    lastTranslation = res.translation;
    copyBtn.disabled = false;
    speakBtn.disabled = false;
    const parts = [res.model, `${res.durationMs} ms`];
    if (res.cached) parts.push("depuis le cache");
    metaEl.textContent = parts.join(" · ");
    return true;
  } catch (err) {
    if (seq !== requestSeq) return false;
    showPlaceholder("La traduction apparaîtra ici.");
    showError(err);
    return false;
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

// ---- Lecture à voix haute ---------------------------------------------------------------------------------

function setSpeaking(value) {
  speaking = value;
  speakBtn.textContent = value ? "Arrêter" : "Écouter";
  speakBtn.title = value ? "Arrêter la lecture" : "Lire la traduction à voix haute";
}

function stopReading() {
  if (speaking) stopSpeaking();
  setSpeaking(false);
}

async function readAloud() {
  if (!lastTranslation) return;
  errorEl.hidden = true;
  try {
    setSpeaking(true);
    const voice = await speakArabic(lastTranslation, { onEnd: () => setSpeaking(false) });
    if (!metaEl.textContent.includes(" · voix ")) metaEl.textContent += ` · voix ${voice.lang}`;
  } catch (err) {
    setSpeaking(false);
    showError(err);
  }
}

function toggleSpeak() {
  if (speaking) stopReading();
  else readAloud();
}

// ---- Traduction vocale : dictée (Web Speech API) → traduction → lecture -----------------------------------

const Recognition = getRecognitionConstructor();

function setListening(listening) {
  micBtn.classList.toggle("listening", listening);
  micBtn.setAttribute("aria-pressed", String(listening));
  micLabel.textContent = listening ? "Stop" : "Dicter";
  hintEl.textContent = listening ? "Parlez… (Stop pour terminer)" : DEFAULT_HINT;
}

/** État de l'autorisation du micro pour l'extension : "granted", "denied", "prompt" ou "unknown". */
async function micPermissionState() {
  try {
    return (await navigator.permissions.query({ name: "microphone" })).state;
  } catch {
    return "unknown";
  }
}

/**
 * Dans un panneau latéral, Chrome n'affiche pas la demande d'autorisation du micro (refus immédiat).
 * On ouvre donc une page de l'extension dans un onglet, où la demande s'affiche normalement ; l'autorisation
 * est accordée à l'origine chrome-extension://<id> et vaut ensuite pour le panneau.
 */
function openMicPermissionPage(message) {
  showError(new Error(message));
  chrome.tabs.create({ url: chrome.runtime.getURL("mic-permission.html") });
}

async function startDictation() {
  if (!Recognition) {
    showError(new Error("La reconnaissance vocale n'est pas disponible dans ce navigateur."));
    return;
  }
  const permission = await micPermissionState();
  if (permission !== "granted") {
    openMicPermissionPage(
      permission === "denied"
        ? "L'accès au micro a été refusé à l'extension. Réautorisez-le dans l'onglet qui vient de s'ouvrir."
        : "Autorisez le micro dans l'onglet qui vient de s'ouvrir (une seule fois), puis recliquez sur « Dicter »."
    );
    return;
  }

  stopReading();
  errorEl.hidden = true;
  const before = sourceEl.value;
  let finalText = "";
  let heard = "";
  let failed = false;

  const rec = new Recognition();
  rec.lang = recognitionLang(languageEl.value);
  rec.interimResults = true; // le texte apparaît pendant qu'on parle
  rec.continuous = false; // s'arrête tout seul après une pause
  rec.maxAlternatives = 1;

  rec.onresult = (event) => {
    let interim = "";
    finalText = "";
    for (const result of event.results) {
      if (result.isFinal) finalText += result[0].transcript;
      else interim += result[0].transcript;
    }
    heard = (finalText + interim).trim();
    sourceEl.value = heard.slice(0, MAX_LENGTH);
    updateCounter();
  };

  rec.onerror = (event) => {
    failed = true;
    if (event.error === "aborted") return;
    if (event.error === "not-allowed" || event.error === "service-not-allowed") {
      openMicPermissionPage(`${recognitionErrorMessage(event.error)} Autorisez-le dans l'onglet qui vient de s'ouvrir.`);
    } else {
      showError(new Error(recognitionErrorMessage(event.error)));
    }
  };

  rec.onend = async () => {
    recognition = null;
    setListening(false);
    const text = (finalText.trim() || heard).slice(0, MAX_LENGTH);
    if (!text || (failed && !finalText.trim())) {
      sourceEl.value = before; // rien d'exploitable : on remet le texte précédent
      updateCounter();
      return;
    }
    sourceEl.value = text;
    updateCounter();
    if (await runTranslation()) readAloud(); // traduction vocale : on lit le résultat automatiquement
  };

  recognition = rec;
  setListening(true);
  try {
    rec.start();
  } catch (err) {
    recognition = null;
    setListening(false);
    showError(err);
  }
}

function toggleDictation() {
  if (recognition) recognition.stop(); // onend lancera la traduction avec ce qui a été entendu
  else startDictation();
}

// ---- Divers -----------------------------------------------------------------------------------------------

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
speakBtn.addEventListener("click", toggleSpeak);
micBtn.addEventListener("click", toggleDictation);
$("open-options").addEventListener("click", openOptions);
sourceEl.addEventListener("input", updateCounter);
sourceEl.addEventListener("keydown", (e) => {
  if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) {
    e.preventDefault();
    runTranslation();
  }
});

if (!Recognition) {
  micBtn.disabled = true;
  micBtn.title = "Reconnaissance vocale indisponible dans ce navigateur";
}

// Si l'autorisation du micro est accordée dans l'onglet dédié, on efface le message d'erreur sans recharger.
navigator.permissions?.query({ name: "microphone" }).then((status) => {
  status.onchange = () => {
    if (status.state === "granted") errorEl.hidden = true;
  };
}).catch(() => {});

// Panneau ouvert par le menu contextuel : lire le texte en attente.
chrome.storage.session.get("pendingSelection").then(({ pendingSelection }) => handleSelection(pendingSelection));
updateCounter();
