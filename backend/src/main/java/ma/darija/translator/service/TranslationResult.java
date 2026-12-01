package ma.darija.translator.service;

/** Résultat métier d'une traduction. */
public record TranslationResult(String translation, String model, long durationMs) {
}
