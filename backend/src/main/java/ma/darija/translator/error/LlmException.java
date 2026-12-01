package ma.darija.translator.error;

/** Erreur lors de l'appel au LLM (réponse invalide, erreur HTTP, timeout) → HTTP 502. */
public class LlmException extends RuntimeException {
    public LlmException(String message) {
        super(message);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
