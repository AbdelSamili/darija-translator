package ma.darija.translator.rest;

import jakarta.annotation.security.PermitAll;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import ma.darija.translator.llm.LlmClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** GET /api/health : état du service, accessible sans authentification. */
@Path("/health")
@PermitAll
@RequestScoped
public class HealthResource {

    @Inject
    LlmClient llmClient;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Map<String, Object> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("provider", llmClient.providerName());
        body.put("model", llmClient.modelName());
        body.put("llmConfigured", llmClient.isConfigured());
        return body;
    }
}
