// Lecture à voix haute de la traduction avec expo-speech (AVSpeechSynthesizer sur iPhone, TTS Android).
// Il n'existe en général pas de voix darija : on prend la voix arabe la plus proche (ar-MA, sinon ar-SA, sinon ar-*).
import * as Speech from "expo-speech";

/** Caractères d'isolation bidirectionnelle (FSI, PDI…) : inutiles à l'oral. */
const BIDI_CONTROLS = /[⁦-⁩‎‏]/g;

/** Langue utilisée si l'appareil ne fournit pas la liste de ses voix. */
export const FALLBACK_LANGUAGE = "ar-SA";

export function cleanForSpeech(text) {
  return String(text ?? "").replace(BIDI_CONTROLS, "").trim();
}

function normLang(lang) {
  return String(lang ?? "").replace("_", "-").toLowerCase();
}

/** ar-MA > ar-SA > autre voix arabe ; à langue égale, la voix « Enhanced » (meilleure qualité) d'abord. */
export function pickArabicVoice(voices) {
  const list = Array.from(voices ?? []);
  const byQuality = (a, b) => Number(b.quality === "Enhanced") - Number(a.quality === "Enhanced");
  for (const wanted of ["ar-ma", "ar-sa"]) {
    const match = list.filter((v) => normLang(v.language) === wanted).sort(byQuality);
    if (match.length) return match[0];
  }
  const anyArabic = list
    .filter((v) => normLang(v.language) === "ar" || normLang(v.language).startsWith("ar-"))
    .sort(byQuality);
  return anyArabic[0] ?? null;
}

export class SpeechError extends Error {}

/**
 * Lit le texte en arabe. Renvoie la langue de la voix utilisée (ex. "ar-SA").
 * `onEnd` est appelé à la fin, à l'arrêt ou en cas d'erreur.
 */
export async function speakArabic(text, { onEnd } = {}) {
  const clean = cleanForSpeech(text);
  if (!clean) throw new SpeechError("Rien à lire.");

  let voices = [];
  try {
    voices = await Speech.getAvailableVoicesAsync();
  } catch {
    voices = [];
  }
  const voice = pickArabicVoice(voices);
  if (!voice && voices.length > 0) {
    throw new SpeechError(
      "Aucune voix arabe sur cet appareil. iPhone : Réglages → Accessibilité → Contenu énoncé → Voix → Arabe."
    );
  }

  await Speech.stop(); // une seule lecture à la fois
  const language = voice ? voice.language : FALLBACK_LANGUAGE;
  Speech.speak(clean, {
    language,
    ...(voice ? { voice: voice.identifier } : {}),
    rate: 0.9,
    onDone: onEnd,
    onStopped: onEnd,
    onError: onEnd,
  });
  return language;
}

export function stopSpeaking() {
  return Speech.stop();
}
