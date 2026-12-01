package ma.darija.translator.llm;

import ma.darija.translator.config.TranslatorConfig;
import ma.darija.translator.error.LlmException;
import ma.darija.translator.error.LlmNotConfiguredException;
import ma.darija.translator.error.LlmQuotaExceededException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void seulLe503EstReessaye() {
        assertTrue(GeminiClient.isTransient(503));
        assertFalse(GeminiClient.isTransient(500));
        assertFalse(GeminiClient.isTransient(429));
        assertFalse(GeminiClient.isTransient(400));
    }

    @Test
    void statut200EstAccepte() {
        assertDoesNotThrow(() -> GeminiClient.checkStatus(200, "{}"));
    }

    @Test
    void cleAbsenteDonneNonConfigureSansAppelReseau() {
        // Transport null : tout appel réseau provoquerait une NullPointerException.
        GeminiClient client = new GeminiClient(config(Map.of()), null, Duration.ZERO);

        assertFalse(client.isConfigured());
        assertThrows(LlmNotConfiguredException.class, () -> client.generate("sys", "texte"));
    }

    @Test
    void leModeleVientDeLEnvironnementPuisDesValeursParDefaut() {
        assertEquals("modele-par-defaut", new GeminiClient(config(Map.of()), null, Duration.ZERO).modelName());
        assertEquals("autre-modele",
                new GeminiClient(config(Map.of("GEMINI_MODEL", "autre-modele")), null, Duration.ZERO).modelName());
    }

    @Test
    void leCorpsDeRequeteContientConsigneEtTexte() {
        String body = GeminiClient.buildRequestBody("consigne", "texte \"échappé\"", "low");
        assertTrue(body.contains("\"systemInstruction\""));
        assertTrue(body.contains("consigne"));
        assertTrue(body.contains("texte \\\"échappé\\\""));
    }

    @Test
    void leRaisonnementEstReduitDansLaRequete() {
        String body = GeminiClient.buildRequestBody("consigne", "texte", "low");
        assertTrue(body.contains("\"generationConfig\":{\"thinkingConfig\":{\"thinkingLevel\":\"low\"}}"), body);
        assertFalse(body.contains("thinkingBudget"), "thinkingBudget est déprécié et incompatible avec thinkingLevel");
    }

    @Test
    void sansNiveauDeRaisonnementAucunThinkingConfig() {
        assertFalse(GeminiClient.buildRequestBody("consigne", "texte", null).contains("thinkingConfig"));
    }

    @Test
    void niveauDeRaisonnementConfigurable() {
        assertEquals("low", config(Map.of()).geminiThinkingLevel(), "défaut : niveau le plus bas de gemini-3.8-flash");
        assertEquals("minimal", config(Map.of("GEMINI_THINKING_LEVEL", "MINIMAL")).geminiThinkingLevel());
        assertNull(config(Map.of("GEMINI_THINKING_LEVEL", "none")).geminiThinkingLevel());
    }

    @Test
    void leCorpsEnvoyeContientLeNiveauConfigure() throws Exception {
        ScriptedTransport t = new ScriptedTransport().then(200, OK_BODY);
        t.capture = true;
        new GeminiClient(config(Map.of("GEMINI_API_KEY", "fausse-cle", "GEMINI_THINKING_LEVEL", "minimal")),
                t, Duration.ZERO).generate("sys", "texte");
        assertTrue(t.lastBody.contains("\"thinkingLevel\":\"minimal\""), t.lastBody);
    }

    @Test
    void delaiDepasseIndiqueLaValeurDuDelai() {
        GeminiClient.Transport timeout = r -> {
            throw new java.net.http.HttpTimeoutException("request timed out");
        };
        LlmException e = assertThrows(LlmException.class, () -> new GeminiClient(
                config(Map.of("GEMINI_API_KEY", "fausse-cle", "GEMINI_TIMEOUT_SECONDS", "45")),
                timeout, Duration.ZERO).generate("sys", "texte"));
        assertTrue(e.getMessage().contains("45 s"), e.getMessage());
    }

    // ---- Nouvelles tentatives, avec un faux transport (aucun appel réseau) ----

    private static final String OK_BODY = """
            {"candidates":[{"content":{"parts":[{"text":"صباح الخير"}]}}]}
            """;

    /** Faux transport : renvoie les réponses prévues dans l'ordre et compte les appels. */
    private static final class ScriptedTransport implements GeminiClient.Transport {
        final Deque<GeminiClient.RawResponse> responses = new ArrayDeque<>();
        int calls;
        boolean capture;
        String lastBody = "";

        ScriptedTransport then(int status, String body) {
            responses.add(new GeminiClient.RawResponse(status, body));
            return this;
        }

        @Override
        public GeminiClient.RawResponse send(java.net.http.HttpRequest request) {
            calls++;
            if (capture) {
                lastBody = readBody(request);
            }
            assertEquals("fausse-cle", request.headers().firstValue("x-goog-api-key").orElse(""));
            return responses.removeFirst();
        }
    }

    /** Lit le corps d'une HttpRequest (BodyPublisher synchrone, en mémoire). */
    private static String readBody(java.net.http.HttpRequest request) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<java.nio.ByteBuffer>() {
            @Override
            public void onSubscribe(java.util.concurrent.Flow.Subscription s) {
                s.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(java.nio.ByteBuffer b) {
                byte[] bytes = new byte[b.remaining()];
                b.get(bytes);
                out.writeBytes(bytes);
            }

            @Override
            public void onError(Throwable t) {
                throw new AssertionError(t);
            }

            @Override
            public void onComplete() {
            }
        });
        return out.toString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static GeminiClient clientWith(ScriptedTransport transport) {
        return new GeminiClient(config(Map.of("GEMINI_API_KEY", "fausse-cle")), transport, Duration.ZERO);
    }

    @Test
    void reponseOkEnUnSeulAppel() {
        ScriptedTransport t = new ScriptedTransport().then(200, OK_BODY);
        assertEquals("صباح الخير", clientWith(t).generate("sys", "texte"));
        assertEquals(1, t.calls);
    }

    @Test
    void quota429JamaisRetente() {
        ScriptedTransport t = new ScriptedTransport().then(429, "{\"error\":{\"message\":\"quota\"}}");
        assertThrows(LlmQuotaExceededException.class, () -> clientWith(t).generate("sys", "texte"));
        assertEquals(1, t.calls, "un 429 ne doit pas être retenté");
    }

    @Test
    void surcharge503RetenteeUneSeuleFois() {
        ScriptedTransport t = new ScriptedTransport().then(503, "{}").then(503, "{}").then(200, OK_BODY);
        LlmException e = assertThrows(LlmException.class, () -> clientWith(t).generate("sys", "texte"));
        assertTrue(e.getMessage().contains("503"));
        assertEquals(2, t.calls, "au plus une nouvelle tentative");
    }

    @Test
    void surcharge503PuisSucces() {
        ScriptedTransport t = new ScriptedTransport().then(503, "{}").then(200, OK_BODY);
        assertEquals("صباح الخير", clientWith(t).generate("sys", "texte"));
        assertEquals(2, t.calls);
    }

    @Test
    void erreur500NonRetentee() {
        ScriptedTransport t = new ScriptedTransport().then(500, "{}");
        assertThrows(LlmException.class, () -> clientWith(t).generate("sys", "texte"));
        assertEquals(1, t.calls);
    }

    @Test
    void fournisseurGemini() {
        assertEquals("gemini", new GeminiClient(config(Map.of()), null, Duration.ZERO).providerName());
    }
}
