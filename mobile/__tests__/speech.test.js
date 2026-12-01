// Tests de la lecture à voix haute : expo-speech est simulé (aucun son, aucun module natif).
import * as Speech from "expo-speech";
import { cleanForSpeech, pickArabicVoice, speakArabic, FALLBACK_LANGUAGE } from "../src/speech";

jest.mock("expo-speech", () => ({
  getAvailableVoicesAsync: jest.fn(),
  speak: jest.fn(),
  stop: jest.fn(() => Promise.resolve()),
}));

const voice = (language, quality = "Default", identifier = `id.${language}.${quality}`) => ({
  language,
  quality,
  identifier,
  name: identifier,
});

beforeEach(() => jest.clearAllMocks());

describe("pickArabicVoice", () => {
  test("préfère ar-MA", () => {
    expect(pickArabicVoice([voice("fr-FR"), voice("ar-SA"), voice("ar-MA")]).language).toBe("ar-MA");
  });

  test("sinon ar-SA", () => {
    expect(pickArabicVoice([voice("ar-EG"), voice("ar-SA")]).language).toBe("ar-SA");
  });

  test("sinon n'importe quelle voix arabe", () => {
    expect(pickArabicVoice([voice("en-US"), voice("ar-EG")]).language).toBe("ar-EG");
  });

  test("préfère la qualité Enhanced à langue égale", () => {
    expect(pickArabicVoice([voice("ar-SA"), voice("ar-SA", "Enhanced")]).quality).toBe("Enhanced");
  });

  test("accepte le format ar_SA (Android)", () => {
    expect(pickArabicVoice([voice("ar_SA")]).language).toBe("ar_SA");
  });

  test("aucune voix arabe → null", () => {
    expect(pickArabicVoice([voice("en-US")])).toBeNull();
    expect(pickArabicVoice(undefined)).toBeNull();
  });
});

test("cleanForSpeech retire les caractères d'isolation bidi", () => {
  expect(cleanForSpeech("[mock] ترجمة : ⁨Hello⁩ ")).toBe("[mock] ترجمة : Hello");
});

describe("speakArabic", () => {
  test("lit avec la voix arabe choisie", async () => {
    Speech.getAvailableVoicesAsync.mockResolvedValue([voice("en-US"), voice("ar-SA", "Default", "com.apple.ar-SA")]);
    const onEnd = jest.fn();
    await expect(speakArabic("صباح الخير", { onEnd })).resolves.toBe("ar-SA");
    expect(Speech.stop).toHaveBeenCalled();
    expect(Speech.speak).toHaveBeenCalledWith(
      "صباح الخير",
      expect.objectContaining({ language: "ar-SA", voice: "com.apple.ar-SA", onDone: onEnd })
    );
  });

  test("retire FSI/PDI avant la lecture", async () => {
    Speech.getAvailableVoicesAsync.mockResolvedValue([voice("ar-MA")]);
    await speakArabic("ترجمة : ⁨Hi⁩");
    expect(Speech.speak.mock.calls[0][0]).toBe("ترجمة : Hi");
  });

  test("liste des voix vide → langue de repli ar-SA", async () => {
    Speech.getAvailableVoicesAsync.mockResolvedValue([]);
    await expect(speakArabic("سلام")).resolves.toBe(FALLBACK_LANGUAGE);
    expect(Speech.speak.mock.calls[0][1].voice).toBeUndefined();
  });

  test("voix disponibles mais aucune arabe → erreur claire", async () => {
    Speech.getAvailableVoicesAsync.mockResolvedValue([voice("en-US")]);
    await expect(speakArabic("سلام")).rejects.toThrow(/Aucune voix arabe/);
    expect(Speech.speak).not.toHaveBeenCalled();
  });

  test("texte vide → erreur", async () => {
    await expect(speakArabic("  ")).rejects.toThrow(/Rien à lire/);
  });
});
