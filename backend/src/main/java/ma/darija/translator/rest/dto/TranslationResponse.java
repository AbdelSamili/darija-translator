package ma.darija.translator.rest.dto;

/** Réponse de POST /api/translate ({@code cached} : servie depuis le cache, sans appel au LLM). */
public record TranslationResponse(String translation, String model, long durationMs, boolean cached) {
}
