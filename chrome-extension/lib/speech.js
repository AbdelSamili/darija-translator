// Synthèse vocale (lecture de la traduction) et reconnaissance vocale (dictée du texte source).
// Aucune permission de manifeste n'est nécessaire : speechSynthesis et webkitSpeechRecognition sont des API web.

/** Caractères d'isolation bidirectionnelle (FSI, PDI…) : inutiles à l'oral, on les retire avant la lecture. */
const BIDI_CONTROLS = /[⁦-⁩‎‏]/g;

export function cleanForSpeech(text) {
  return String(text ?? "").replace(BIDI_CONTROLS, "").trim();
}

function normLang(lang) {
  return String(lang ?? "").replace("_", "-").toLowerCase();
}

/**
 * Il n'existe en général pas de voix darija : on prend la voix arabe la plus proche.
 * Ordre : ar-MA (Maroc) > ar-SA (Arabie saoudite, arabe standard) > n'importe quelle voix ar-* > null.
 * À préférence égale, une voix locale (hors ligne) passe avant une voix en ligne.
 */
export function pickArabicVoice(voices) {
  const list = Array.from(voices ?? []);
  const byLocal = (a, b) => Number(b.localService === true) - Number(a.localService === true);
  for (const wanted of ["ar-ma", "ar-sa"]) {
    const match = list.filter((v) => normLang(v.lang) === wanted).sort(byLocal);
    if (match.length) return match[0];
  }
  const anyArabic = list.filter((v) => normLang(v.lang) === "ar" || normLang(v.lang).startsWith("ar-")).sort(byLocal);
  return anyArabic[0] ?? null;
}

/** Langue de la reconnaissance vocale selon la langue source choisie dans le panneau. */
export function recognitionLang(sourceLanguage) {
  const map = { en: "en-US", fr: "fr-FR", es: "es-ES", ar: "ar-MA", de: "de-DE" };
  return map[sourceLanguage] ?? "en-US";
}

/** La liste des voix se charge en asynchrone dans Chrome : on attend `voiceschanged` (au plus `timeoutMs`). */
export function loadVoices(synth = globalThis.speechSynthesis, timeoutMs = 1500) {
  if (!synth) return Promise.resolve([]);
  const now = synth.getVoices();
  if (now.length) return Promise.resolve(now);
  return new Promise((resolve) => {
    const done = () => {
      clearTimeout(timer);
      synth.removeEventListener("voiceschanged", done);
      resolve(synth.getVoices());
    };
    const timer = setTimeout(done, timeoutMs);
    synth.addEventListener("voiceschanged", done);
  });
}

export class SpeechError extends Error {}

/**
 * Lit le texte avec la meilleure voix arabe disponible.
 * Renvoie la voix utilisée ; `onEnd` est appelé à la fin de la lecture (ou à son interruption).
 */
export async function speakArabic(text, { onEnd } = {}) {
  const synth = globalThis.speechSynthesis;
  if (!synth) throw new SpeechError("La synthèse vocale n'est pas disponible dans ce navigateur.");
  const clean = cleanForSpeech(text);
  if (!clean) throw new SpeechError("Rien à lire.");

  const voice = pickArabicVoice(await loadVoices(synth));
  if (!voice) {
    throw new SpeechError(
      "Aucune voix arabe n'est installée. Sous Windows : Paramètres → Heure et langue → Voix → ajouter « Arabe »."
    );
  }

  synth.cancel(); // une seule lecture à la fois
  const utterance = new SpeechSynthesisUtterance(clean);
  utterance.voice = voice;
  utterance.lang = voice.lang;
  utterance.rate = 0.9;
  utterance.onend = () => onEnd?.();
  utterance.onerror = () => onEnd?.();
  synth.speak(utterance);
  return voice;
}

export function stopSpeaking() {
  globalThis.speechSynthesis?.cancel();
}

/** Constructeur de reconnaissance vocale de Chrome (préfixé), ou null. */
export function getRecognitionConstructor() {
  return globalThis.SpeechRecognition ?? globalThis.webkitSpeechRecognition ?? null;
}

/** Messages clairs pour les erreurs de la reconnaissance vocale. */
export function recognitionErrorMessage(code) {
  switch (code) {
    case "no-speech":
      return "Aucune parole détectée. Parlez juste après avoir cliqué sur le micro.";
    case "audio-capture":
      return "Aucun micro détecté. Vérifiez qu'un micro est branché et activé.";
    case "network":
      return "La reconnaissance vocale de Chrome nécessite une connexion Internet (l'audio est traité par Google).";
    case "not-allowed":
    case "service-not-allowed":
      return "L'accès au micro n'est pas autorisé pour l'extension.";
    case "language-not-supported":
      return "Cette langue n'est pas prise en charge par la reconnaissance vocale.";
    default:
      return `Erreur de reconnaissance vocale (${code}).`;
  }
}
