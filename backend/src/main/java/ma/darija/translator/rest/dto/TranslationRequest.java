package ma.darija.translator.rest.dto;

/** Corps de POST /api/translate. {@code sourceLanguage} est facultatif (détection automatique). */
public record TranslationRequest(String text, String sourceLanguage) {
}
