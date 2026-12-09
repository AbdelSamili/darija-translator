package ma.darija.translator.error;

/** Clé API du LLM absente, ou refusée par le fournisseur (401) → HTTP 503. */
public class LlmNotConfiguredException extends RuntimeException {
    public LlmNotConfiguredException(String message) {
        super(message);
    }
}
