package ma.darija.translator.llm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import ma.darija.translator.config.TranslatorConfig;
import ma.darija.translator.error.LlmException;
import ma.darija.translator.error.LlmNotConfiguredException;
import ma.darija.translator.error.LlmQuotaExceededException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Client Groq testé contre un serveur HTTP simulé (JDK {@code HttpServer} sur 127.0.0.1, port libre).
 * Aucun appel à Groq : l'URL de base pointe toujours vers ce serveur local, avec une fausse clé.
 */
class GroqClientTest {

    private static final String FAKE_KEY = "fausse-cle-de-test";
    private static final Duration TEST_TIMEOUT = Duration.ofMillis(500);

    /** Réponse prévue par le faux serveur. */
    private record Scripted(int status, String body, Map<String, String> headers, long delayMs) {
    }

    /** Requête reçue par le faux serveur. */
    private record Received(String method, String path, String authorization, String contentType, String body) {
    }

    private HttpServer server;
    private ExecutorService executor;
    private final ConcurrentLinkedDeque<Scripted> script = new ConcurrentLinkedDeque<>();
    private final List<Received> received = new java.util.concurrent.CopyOnWriteArrayList<>();
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "faux-serveur-groq");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                exchange.getRequestHeaders().getFirst("Authorization"),
                exchange.getRequestHeaders().getFirst("Content-Type"), body));
        Scripted next = script.pollFirst();
        if (next == null) {
            next = new Scripted(500, "{\"error\":{\"message\":\"réponse non prévue par le test\"}}", Map.of(), 0);
        }
        try {
            if (next.delayMs() > 0) {
                Thread.sleep(next.delayMs());
            }
            byte[] bytes = next.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            next.headers().forEach((k, v) -> exchange.getResponseHeaders().add(k, v));
            exchange.sendResponseHeaders(next.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            // le client a abandonné (délai dépassé)
        } finally {
            exchange.close();
        }
    }

    private GroqClientTest then(int status, String body) {
        return then(status, body, Map.of(), 0);
    }

    private GroqClientTest then(int status, String body, Map<String, String> headers, long delayMs) {
        script.add(new Scripted(status, body, headers, delayMs));
        return this;
    }

    private static String okBody(String content) {
        return Json.createObjectBuilder()
                .add("id", "chatcmpl-test")
                .add("object", "chat.completion")
                .add("model", "openai/gpt-oss-120b")
                .add("choices", Json.createArrayBuilder().add(Json.createObjectBuilder()
                        .add("index", 0)
                        .add("message", Json.createObjectBuilder().add("role", "assistant").add("content", content))
                        .add("finish_reason", "stop")))
                .build().toString();
    }

    private TranslatorConfig config(Map<String, String> extraEnv) {
        Map<String, String> env = new HashMap<>();
        env.put("GROQ_API_KEY", FAKE_KEY);
        env.put("GROQ_BASE_URL", baseUrl);
        env.putAll(extraEnv);
        return new TranslatorConfig(env, new Properties());
    }

    private GroqClient client() {
        return client(Map.of());
    }

    private GroqClient client(Map<String, String> extraEnv) {
        return new GroqClient(config(extraEnv), HttpClient.newHttpClient(), TEST_TIMEOUT, Duration.ZERO);
    }

    // ---- Succès ----

    @Test
    void succesRenvoieLaTraductionEtEnvoieUneRequeteConforme() {
        then(200, okBody("صباح الخير"));

        assertEquals("صباح الخير", client().generate("consigne système", "<texte>\nGood morning\n</texte>"));

        assertEquals(1, received.size());
        Received r = received.get(0);
        assertEquals("POST", r.method());
        assertEquals("/openai/v1/chat/completions", r.path());
        assertEquals("Bearer " + FAKE_KEY, r.authorization());
        assertTrue(r.contentType().startsWith("application/json"), r.contentType());

        JsonObject json = Json.createReader(new StringReader(r.body())).readObject();
        assertEquals("openai/gpt-oss-120b", json.getString("model"));
        assertEquals("low", json.getString("reasoning_effort"));
        assertEquals(0.2, json.getJsonNumber("temperature").doubleValue(), 1e-9);
        assertEquals(2048, json.getInt("max_completion_tokens"));
        assertFalse(json.getBoolean("stream"));
        JsonArray messages = json.getJsonArray("messages");
        assertEquals(2, messages.size());
        assertEquals("system", messages.getJsonObject(0).getString("role"));
        assertEquals("consigne système", messages.getJsonObject(0).getString("content"));
        assertEquals("user", messages.getJsonObject(1).getString("role"));
        assertEquals("<texte>\nGood morning\n</texte>", messages.getJsonObject(1).getString("content"));
    }

    @Test
    void modeleRaisonnementEtJetonsConfigurables() {
        then(200, okBody("ok"));
        client(Map.of("GROQ_MODEL", "autre/modele", "GROQ_REASONING_EFFORT", "none", "GROQ_MAX_TOKENS", "512"))
                .generate("sys", "texte");

        JsonObject json = Json.createReader(new StringReader(received.get(0).body())).readObject();
        assertEquals("autre/modele", json.getString("model"));
        assertFalse(json.containsKey("reasoning_effort"), "none : paramètre non envoyé");
        assertEquals(512, json.getInt("max_completion_tokens"));
    }

    @Test
    void modeleParDefautEtNomDuFournisseur() {
        GroqClient c = client();
        assertEquals("openai/gpt-oss-120b", c.modelName());
        assertEquals("groq", c.providerName());
        assertTrue(c.isConfigured());
    }

    // ---- Clé absente ou refusée ----

    @Test
    void cleAbsenteDonneNonConfigureSansAppelReseau() {
        GroqClient c = new GroqClient(new TranslatorConfig(Map.of("GROQ_BASE_URL", baseUrl), new Properties()),
                HttpClient.newHttpClient(), TEST_TIMEOUT, Duration.ZERO);

        assertFalse(c.isConfigured());
        LlmNotConfiguredException e = assertThrows(LlmNotConfiguredException.class, () -> c.generate("sys", "texte"));
        assertTrue(e.getMessage().contains("GROQ_API_KEY"), e.getMessage());
        assertTrue(received.isEmpty(), "aucune requête ne doit partir sans clé");
    }

    @Test
    void statut401DonneCleRefuseeSansRevelerLaCle() {
        then(401, "{\"error\":{\"message\":\"Invalid API Key\",\"type\":\"invalid_request_error\",\"code\":\"invalid_api_key\"}}");

        LlmNotConfiguredException e = assertThrows(LlmNotConfiguredException.class,
                () -> client().generate("sys", "texte"));
        assertTrue(e.getMessage().contains("401"), e.getMessage());
        assertTrue(e.getMessage().contains("GROQ_API_KEY"), e.getMessage());
        assertFalse(e.getMessage().contains(FAKE_KEY), "la clé ne doit jamais apparaître dans un message");
        assertEquals(1, received.size());
    }

    // ---- Quota ----

    @Test
    void statut429DonneQuotaAvecRetryAfterEtSansNouvelleTentative() {
        then(429, "{\"error\":{\"message\":\"Rate limit reached for model\",\"type\":\"tokens\"}}",
                Map.of("Retry-After", "7"), 0);

        LlmQuotaExceededException e = assertThrows(LlmQuotaExceededException.class,
                () -> client().generate("sys", "texte"));
        assertEquals(7L, e.retryAfterSeconds());
        assertTrue(e.getMessage().contains("7 s"), e.getMessage());
        assertTrue(e.getMessage().contains("Rate limit reached"), e.getMessage());
        assertEquals(1, received.size(), "un 429 ne doit pas être retenté");
    }

    @Test
    void statut429SansRetryAfter() {
        then(429, "{}");
        LlmQuotaExceededException e = assertThrows(LlmQuotaExceededException.class,
                () -> client().generate("sys", "texte"));
        assertNull(e.retryAfterSeconds());
        assertTrue(e.getMessage().contains("plus tard"), e.getMessage());
    }

    @Test
    void lectureDeRetryAfter() {
        assertEquals(7L, GroqClient.parseRetryAfter("7"));
        assertEquals(3L, GroqClient.parseRetryAfter(" 2.1 "));
        assertNull(GroqClient.parseRetryAfter("Wed, 09 Dec 2026 10:00:00 GMT"));
        assertNull(GroqClient.parseRetryAfter(""));
        assertNull(GroqClient.parseRetryAfter(null));
        assertNull(GroqClient.parseRetryAfter("-1"));
    }

    // ---- Erreurs serveur ----

    @Test
    void erreur500NonRetentee() {
        then(500, "{\"error\":{\"message\":\"Internal Server Error\"}}");
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertFalse(e instanceof LlmQuotaExceededException);
        assertTrue(e.getMessage().contains("500"), e.getMessage());
        assertEquals(1, received.size());
    }

    @Test
    void erreur502DonneErreurLlm() {
        then(502, "");
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertTrue(e.getMessage().contains("502"), e.getMessage());
    }

    @Test
    void surcharge503RetenteeUneSeuleFoisPuisSucces() {
        then(503, "{\"error\":{\"message\":\"over capacity\"}}").then(200, okBody("شكرا بزاف"));
        assertEquals("شكرا بزاف", client().generate("sys", "texte"));
        assertEquals(2, received.size());
    }

    @Test
    void surcharge503RetenteeAuPlusUneFois() {
        then(503, "{}").then(503, "{}").then(200, okBody("trop tard"));
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertTrue(e.getMessage().contains("503"), e.getMessage());
        assertEquals(2, received.size(), "au plus une nouvelle tentative");
    }

    @Test
    void erreur400DonneErreurLlmAvecLeDetail() {
        then(400, "{\"error\":{\"message\":\"model does not support reasoning_effort\"}}");
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertInstanceOf(LlmException.class, e);
        assertTrue(e.getMessage().contains("reasoning_effort"), e.getMessage());
    }

    // ---- Délai dépassé ----

    @Test
    void delaiDepasseDonneErreurLlmClaire() {
        then(200, okBody("trop lent"), Map.of(), 3000);

        long start = System.nanoTime();
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertTrue(e.getMessage().contains("pas répondu à temps"), e.getMessage());
        assertTrue(e.getMessage().contains("GROQ_TIMEOUT_SECONDS"), e.getMessage());
        assertTrue(elapsedMs < 2500, "le client doit abandonner au bout du délai, pas attendre la réponse : " + elapsedMs);
        assertEquals(1, received.size(), "un délai dépassé n'est pas retenté");
    }

    @Test
    void serveurInjoignableDonneErreurLlm() {
        String deadUrl = baseUrl;
        server.stop(0);
        GroqClient c = new GroqClient(new TranslatorConfig(
                Map.of("GROQ_API_KEY", FAKE_KEY, "GROQ_BASE_URL", deadUrl), new Properties()),
                HttpClient.newHttpClient(), TEST_TIMEOUT, Duration.ZERO);
        LlmException e = assertThrows(LlmException.class, () -> c.generate("sys", "texte"));
        assertFalse(e instanceof LlmQuotaExceededException);
    }

    // ---- Réponses vides ou illisibles ----

    @Test
    void contenuVideEstUneErreur() {
        then(200, okBody("   "));
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertTrue(e.getMessage().contains("vide"), e.getMessage());
    }

    @Test
    void contenuVideParLimiteDeJetonsSuggereGroqMaxTokens() {
        then(200, "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"finish_reason\":\"length\"}]}");
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertTrue(e.getMessage().contains("GROQ_MAX_TOKENS"), e.getMessage());
    }

    @Test
    void contenuNullEstUneErreur() {
        then(200, "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":null},\"finish_reason\":\"stop\"}]}");
        assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
    }

    @Test
    void aucunChoixEstUneErreur() {
        then(200, "{\"choices\":[]}");
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertTrue(e.getMessage().contains("aucune traduction"), e.getMessage());
    }

    @Test
    void corpsVideEstUneErreur() {
        then(200, "");
        assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
    }

    @Test
    void jsonInvalideEstUneErreur() {
        then(200, "pas du json");
        LlmException e = assertThrows(LlmException.class, () -> client().generate("sys", "texte"));
        assertTrue(e.getMessage().contains("illisible"), e.getMessage());
    }

    @Test
    void seulLe503EstReessaye() {
        assertTrue(GroqClient.isTransient(503));
        assertFalse(GroqClient.isTransient(429));
        assertFalse(GroqClient.isTransient(500));
        assertFalse(GroqClient.isTransient(401));
    }

    @Test
    void configurationParDefautDeGroq() {
        TranslatorConfig c = new TranslatorConfig(Map.of(), new Properties());
        assertNull(c.groqApiKey());
        assertEquals("https://api.groq.com/openai/v1", c.groqBaseUrl());
        assertEquals(Duration.ofSeconds(15), c.groqTimeout());
        assertEquals("low", c.groqReasoningEffort());
        assertEquals("groq", c.llmProvider());
        assertEquals("http://x/v1", new TranslatorConfig(Map.of("GROQ_BASE_URL", "http://x/v1/"), new Properties())
                .groqBaseUrl());
    }
}
