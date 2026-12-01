package ma.darija.translator.error;

/** Texte à traduire invalide (vide, trop long, langue mal formée) → HTTP 400. */
public class InvalidInputException extends RuntimeException {
    public InvalidInputException(String message) {
        super(message);
    }
}
