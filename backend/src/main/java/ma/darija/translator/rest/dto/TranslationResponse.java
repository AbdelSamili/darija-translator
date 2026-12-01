package ma.darija.translator.rest.dto;

/** Réponse de POST /api/translate. */
public record TranslationResponse(String translation, String model, long durationMs) {
}
