package ma.darija.translator.error;

/** Quota du LLM dépassé (Gemini renvoie 429) → HTTP 429. */
public class LlmQuotaExceededException extends LlmException {
    public LlmQuotaExceededException(String message) {
        super(message);
    }
}
