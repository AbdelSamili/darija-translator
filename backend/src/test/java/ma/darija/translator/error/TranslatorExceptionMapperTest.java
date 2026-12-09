package ma.darija.translator.error;

import ma.darija.translator.rest.dto.ErrorResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TranslatorExceptionMapperTest {

    private final TranslatorExceptionMapper mapper = new TranslatorExceptionMapper();

    private void assertMapped(Throwable e, int status, String error) {
        ErrorResponse body = mapper.toErrorResponse(e);
        assertEquals(status, body.status());
        assertEquals(error, body.error());
    }

    @Test
    void texteInvalideDonne400() {
        assertMapped(new InvalidInputException("vide"), 400, "INVALID_INPUT");
        assertEquals("vide", mapper.toErrorResponse(new InvalidInputException("vide")).message());
    }

    @Test
    void erreurDuLlmDonne502() {
        assertMapped(new LlmException("panne"), 502, "LLM_ERROR");
    }

    @Test
    void quotaDepasseDonne429() {
        assertMapped(new LlmQuotaExceededException("quota"), 429, "LLM_QUOTA_EXCEEDED");
    }

    @Test
    void quotaAvecDelaiDonneEnTeteRetryAfter() {
        assertMapped(new LlmQuotaExceededException("quota", 7L), 429, "LLM_QUOTA_EXCEEDED");
        assertEquals(7L, TranslatorExceptionMapper.retryAfterSeconds(new LlmQuotaExceededException("quota", 7L)));
        assertNull(TranslatorExceptionMapper.retryAfterSeconds(new LlmQuotaExceededException("quota")));
        assertNull(TranslatorExceptionMapper.retryAfterSeconds(new LlmException("panne")));
    }

    @Test
    void cleAbsenteDonne503() {
        assertMapped(new LlmNotConfiguredException("pas de clé"), 503, "LLM_NOT_CONFIGURED");
    }

    @Test
    void jsonMalformeDonne400() {
        assertMapped(new jakarta.json.bind.JsonbException("EOF"), 400, "INVALID_JSON");
        assertMapped(new RuntimeException(new jakarta.json.JsonException("EOF")), 400, "INVALID_JSON");
    }

    @Test
    void erreurInattendueDonne500SansDetailInterne() {
        ErrorResponse body = mapper.toErrorResponse(new IllegalStateException("secret interne"));
        assertEquals(500, body.status());
        assertEquals("Erreur interne du serveur.", body.message());
    }
}
