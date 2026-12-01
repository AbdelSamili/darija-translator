package ma.darija.translator.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import ma.darija.translator.error.InvalidInputException;
import ma.darija.translator.rest.dto.TranslationRequest;
import ma.darija.translator.rest.dto.TranslationResponse;
import ma.darija.translator.service.TranslationResult;
import ma.darija.translator.service.TranslationService;

/** Ressource REST de traduction : POST /api/translate, réservée au rôle "translator". */
@Path("/translate")
@RolesAllowed("translator")
@RequestScoped
public class TranslatorResource {

    @Inject
    TranslationService translationService;

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON + ";charset=UTF-8")
    public TranslationResponse translate(TranslationRequest request) {
        if (request == null) {
            throw new InvalidInputException("Corps JSON manquant : {\"text\": \"...\", \"sourceLanguage\": \"en\"}.");
        }
        TranslationResult result = translationService.translate(request.text(), request.sourceLanguage());
        return new TranslationResponse(result.translation(), result.model(), result.durationMs(), result.cached());
    }
}
