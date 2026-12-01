package ma.darija.translator.service;

/** Résultat métier d'une traduction ({@code cached} : servie depuis le cache, sans appel au LLM). */
public record TranslationResult(String translation, String model, long durationMs, boolean cached) {
}
