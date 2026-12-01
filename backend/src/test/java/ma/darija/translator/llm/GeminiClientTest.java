package ma.darija.translator.llm;

import ma.darija.translator.config.TranslatorConfig;
import ma.darija.translator.error.LlmException;
import ma.darija.translator.error.LlmNotConfiguredException;
import ma.darija.translator.error.LlmQuotaExceededException;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiClientTest {

    private static TranslatorConfig config(Map<String, String> env) {
        Properties defaults = new Properties();
        defaults.setProperty("gemini.model", "modele-par-defaut");
        return new TranslatorConfig(env, defaults);
    }

    @Test
    void extraitLeTexteDeLaReponse() {
        String body = """
                {"candidates":[{"content":{"role":"model","parts":[{"text":"صباح "},{"text":"الخير"}]},
                 "finishReason":"STOP"}]}
                """;
        assertEquals("صباح الخير", GeminiClient.extractText(body));
    }

    @Test
    void reponseSansCandidatEstUneErreur() {
        String body = """
                {"promptFeedback":{"blockReason":"SAFETY"}}
                """;
        LlmException e = assertThrows(LlmException.class, () -> GeminiClient.extractText(body));
        assertTrue(e.getMessage().contains("SAFETY"));
    }

    @Test
    void reponseSansTexteEstUneErreur() {
        String body = """
                {"candidates":[{"finishReason":"MAX_TOKENS"}]}
                """;
        LlmException e = assertThrows(LlmException.class, () -> GeminiClient.extractText(body));
        assertTrue(e.getMessage().contains("MAX_TOKENS"));
    }

    @Test
    void jsonInvalideEstUneErreur() {
        assertThrows(LlmException.class, () -> GeminiClient.extractText("pas du json"));
    }

    @Test
    void statut429DonneQuotaDepasse() {
        String body = """
                {"error":{"code":429,"message":"Resource has been exhausted","status":"RESOURCE_EXHAUSTED"}}
                """;
        LlmQuotaExceededException e = assertThrows(LlmQuotaExceededException.class,
                () -> GeminiClient.checkStatus(429, body));
        assertTrue(e.getMessage().contains("Resource has been exhausted"));
    }

    @Test
    void autresStatutsDonnentErreurLlm() {
        for (int status : new int[]{400, 403, 404, 500, 503}) {
            LlmException e = assertThrows(LlmException.class, () -> GeminiClient.checkStatus(status, "{}"));
            assertFalse(e instanceof LlmQuotaExceededException);
            assertTrue(e.getMessage().contains(String.valueOf(status)));
        }
    }

    @Test
    void seulesLesSurchargesTemporairesSontReessayees() {
        assertTrue(GeminiClient.isTransient(503));
        assertTrue(GeminiClient.isTransient(500));
        assertFalse(GeminiClient.isTransient(429));
        assertFalse(GeminiClient.isTransient(400));
    }

    @Test
    void statut200EstAccepte() {
        assertDoesNotThrow(() -> GeminiClient.checkStatus(200, "{}"));
    }

    @Test
    void cleAbsenteDonneNonConfigureSansAppelReseau() {
        // HttpClient null : tout appel réseau provoquerait une NullPointerException.
        GeminiClient client = new GeminiClient(config(Map.of()), null);

        assertFalse(client.isConfigured());
        assertThrows(LlmNotConfiguredException.class, () -> client.generate("sys", "texte"));
    }

    @Test
    void leModeleVientDeLEnvironnementPuisDesValeursParDefaut() {
        assertEquals("modele-par-defaut", new GeminiClient(config(Map.of()), null).modelName());
        assertEquals("autre-modele",
                new GeminiClient(config(Map.of("GEMINI_MODEL", "autre-modele")), null).modelName());
    }

    @Test
    void leCorpsDeRequeteContientConsigneEtTexte() {
        String body = GeminiClient.buildRequestBody("consigne", "texte \"échappé\"");
        assertTrue(body.contains("\"systemInstruction\""));
        assertTrue(body.contains("consigne"));
        assertTrue(body.contains("texte \\\"échappé\\\""));
    }
}
