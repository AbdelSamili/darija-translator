package ma.darija.translator.error;

/**
 * Quota du LLM dépassé (Groq ou Gemini renvoie 429) → HTTP 429.
 * Si le fournisseur indique un délai ({@code Retry-After}), il est conservé et renvoyé au client.
 */
public class LlmQuotaExceededException extends LlmException {

    private final Long retryAfterSeconds;

    public LlmQuotaExceededException(String message) {
        this(message, null);
    }

    public LlmQuotaExceededException(String message, Long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** Délai conseillé avant de réessayer, en secondes, ou {@code null} s'il est inconnu. */
    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
