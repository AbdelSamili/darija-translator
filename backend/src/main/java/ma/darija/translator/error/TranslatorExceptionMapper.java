package ma.darija.translator.error;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import ma.darija.translator.rest.dto.ErrorResponse;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Traduit toutes les exceptions en réponse JSON {@link ErrorResponse} :
 * 400 entrée invalide, 429 quota du LLM (avec {@code Retry-After} si connu), 502 erreur du LLM,
 * 503 clé du LLM absente ou refusée,
 * code d'origine pour les erreurs Jakarta REST (JSON malformé, 404, 405…), 500 sinon.
 */
@Provider
public class TranslatorExceptionMapper implements ExceptionMapper<Throwable> {

    private static final Logger LOG = Logger.getLogger(TranslatorExceptionMapper.class.getName());

    @Override
    public Response toResponse(Throwable e) {
        ErrorResponse body = toErrorResponse(e);
        Response.ResponseBuilder response = Response.status(body.status())
                .type(MediaType.APPLICATION_JSON + ";charset=UTF-8")
                .entity(body);
        Long retryAfter = retryAfterSeconds(e);
        if (retryAfter != null) {
            // Délai indiqué par le fournisseur LLM, recopié pour le client (en-tête facultatif, ignoré par nos clients).
            response.header("Retry-After", retryAfter);
        }
        return response.build();
    }

    /** Valeur de l'en-tête {@code Retry-After} à renvoyer (quota du LLM avec délai connu), sinon {@code null}. */
    static Long retryAfterSeconds(Throwable e) {
        return e instanceof LlmQuotaExceededException quota ? quota.retryAfterSeconds() : null;
    }

    ErrorResponse toErrorResponse(Throwable e) {
        if (e instanceof InvalidInputException) {
            return new ErrorResponse(400, "INVALID_INPUT", e.getMessage());
        }
        if (e instanceof LlmQuotaExceededException) {
            return new ErrorResponse(429, "LLM_QUOTA_EXCEEDED", e.getMessage());
        }
        if (e instanceof LlmException) {
            return new ErrorResponse(502, "LLM_ERROR", e.getMessage());
        }
        if (e instanceof LlmNotConfiguredException) {
            return new ErrorResponse(503, "LLM_NOT_CONFIGURED", e.getMessage());
        }
        if (isJsonError(e)) {
            return new ErrorResponse(400, "INVALID_JSON",
                    "Corps JSON invalide : attendu {\"text\": \"...\", \"sourceLanguage\": \"en\"}.");
        }
        if (e instanceof WebApplicationException wae) {
            int status = wae.getResponse().getStatus();
            String message = status == 400
                    ? "Requête invalide : le corps doit être un JSON {\"text\": \"...\", \"sourceLanguage\": \"en\"}."
                    : wae.getResponse().getStatusInfo().getReasonPhrase();
            return new ErrorResponse(status, "HTTP_" + status, message);
        }
        LOG.log(Level.SEVERE, "Erreur inattendue", e);
        return new ErrorResponse(500, "INTERNAL_ERROR", "Erreur interne du serveur.");
    }

    /** JSON du client illisible (JSON-B / JSON-P), éventuellement enveloppé dans une autre exception. */
    private static boolean isJsonError(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof jakarta.json.bind.JsonbException || t instanceof jakarta.json.JsonException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }
}
