package ma.darija.translator.rest.dto;

/** Corps JSON renvoyé pour toute erreur. */
public record ErrorResponse(int status, String error, String message) {
}
