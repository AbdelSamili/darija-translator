package ma.darija.translator.llm;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Typed;
import jakarta.inject.Inject;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import ma.darija.translator.config.TranslatorConfig;
import ma.darija.translator.error.LlmException;
import ma.darija.translator.error.LlmNotConfiguredException;
import ma.darija.translator.error.LlmQuotaExceededException;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Client de l'API Google Gemini (endpoint REST {@code models/{model}:generateContent}).
 * La clé est lue depuis {@code GEMINI_API_KEY} et envoyée dans l'en-tête {@code x-goog-api-key}.
 *
 * <p>Économie de quota : une seule nouvelle tentative, uniquement sur 503 (surcharge passagère),
 * après un délai ; jamais sur 429 (quota épuisé : réessayer consommerait du quota pour rien).
 *
 * <p>Le raisonnement (thinking) du modèle est réduit au minimum ({@code GEMINI_THINKING_LEVEL}) :
 * une traduction n'en a pas besoin, et il rallonge fortement le temps de réponse.
 * Le temps de réponse de chaque appel est écrit dans les logs.
 *
 * <p>{@code @Typed} : ce bean n'est pas injectable comme {@link LlmClient} ; c'est
 * {@link LlmClientProducer} qui choisit le fournisseur actif.
 */
@ApplicationScoped
@Typed(GeminiClient.class)
public class GeminiClient implements LlmClient {

    private static final Logger LOG = Logger.getLogger(GeminiClient.class.getName());
    static final int MAX_RETRIES = 1;

    /** Réponse HTTP minimale (statut + corps). */
    record RawResponse(int status, String body) {
    }

    /** Envoi HTTP, remplaçable dans les tests (aucun appel réseau). */
    @FunctionalInterface
    interface Transport {
        RawResponse send(HttpRequest request) throws IOException, InterruptedException;
    }

    private TranslatorConfig config;
    private Transport transport;
    private Duration retryDelay;

    /** Requis par CDI (proxy). */
    protected GeminiClient() {
    }

    @Inject
    public GeminiClient(TranslatorConfig config) {
        this(config, httpTransport(config), config.geminiRetryDelay());
    }

    GeminiClient(TranslatorConfig config, Transport transport, Duration retryDelay) {
        this.config = config;
        this.transport = transport;
        this.retryDelay = retryDelay;
    }

    private static Transport httpTransport(TranslatorConfig config) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(config.geminiTimeout()).build();
        return request -> {
            HttpResponse<String> r = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new RawResponse(r.statusCode(), r.body());
        };
    }

    @Override
    public String providerName() {
        return "gemini";
    }

    @Override
    public String modelName() {
        return config.geminiModel();
    }

    @Override
    public boolean isConfigured() {
        return config.geminiApiKey() != null;
    }

    @Override
    public String generate(String systemInstruction, String userPrompt) {
        String apiKey = config.geminiApiKey();
        if (apiKey == null) {
            throw new LlmNotConfiguredException(
                    "La clé API Gemini est absente : définissez la variable d'environnement GEMINI_API_KEY.");
        }

        URI uri = URI.create(config.geminiBaseUrl() + "/models/" + modelName() + ":generateContent");
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(config.geminiTimeout())
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(
                        buildRequestBody(systemInstruction, userPrompt, config.geminiThinkingLevel()),
                        StandardCharsets.UTF_8))
                .build();

        RawResponse response;
        try {
            response = timedSend(request, 1);
            for (int retry = 1; retry <= MAX_RETRIES && isTransient(response.status()); retry++) {
                LOG.log(Level.INFO, "Gemini surchargé (HTTP 503), nouvelle tentative dans {0} ms",
                        retryDelay.toMillis());
                Thread.sleep(retryDelay.toMillis());
                response = timedSend(request, retry + 1);
            }
        } catch (HttpTimeoutException e) {
            throw new LlmException("Gemini n'a pas répondu à temps (délai max : "
                    + config.geminiTimeout().toSeconds() + " s, réglable avec GEMINI_TIMEOUT_SECONDS).", e);
        } catch (IOException e) {
            throw new LlmException("Impossible de joindre l'API Gemini : " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Appel à Gemini interrompu.", e);
        }

        checkStatus(response.status(), response.body());
        return extractText(response.body());
    }

    /** Envoie la requête et journalise le temps de réponse de Gemini (succès, erreur HTTP ou délai dépassé). */
    private RawResponse timedSend(HttpRequest request, int attempt) throws IOException, InterruptedException {
        long start = System.nanoTime();
        try {
            RawResponse response = transport.send(request);
            LOG.log(Level.INFO, "Appel Gemini (modèle {0}, tentative {1}) : HTTP {2} en {3} ms",
                    new Object[]{modelName(), attempt, response.status(), elapsedMillis(start)});
            return response;
        } catch (HttpTimeoutException e) {
            LOG.log(Level.WARNING, "Appel Gemini (modèle {0}, tentative {1}) : pas de réponse après {2} ms "
                            + "(délai max GEMINI_TIMEOUT_SECONDS = {3} s)",
                    new Object[]{modelName(), attempt, elapsedMillis(start), config.geminiTimeout().toSeconds()});
            throw e;
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Appel Gemini (modèle {0}, tentative {1}) : échec réseau après {2} ms : {3}",
                    new Object[]{modelName(), attempt, elapsedMillis(start), e.getMessage()});
            throw e;
        }
    }

    /** Durée écoulée en ms, sous forme de texte (évite le séparateur de milliers de MessageFormat). */
    private static String elapsedMillis(long startNanos) {
        return Long.toString((System.nanoTime() - startNanos) / 1_000_000);
    }

    /** Seule la surcharge passagère (503) justifie une nouvelle tentative ; jamais le 429 (quota). */
    static boolean isTransient(int status) {
        return status == 503;
    }

    /**
     * Construit le corps JSON de la requête generateContent.
     *
     * @param thinkingLevel niveau de raisonnement ({@code generationConfig.thinkingConfig.thinkingLevel}),
     *                      ou {@code null} pour laisser le défaut du modèle
     */
    static String buildRequestBody(String systemInstruction, String userPrompt, String thinkingLevel) {
        JsonObjectBuilder body = Json.createObjectBuilder()
                .add("systemInstruction", Json.createObjectBuilder()
                        .add("parts", Json.createArrayBuilder()
                                .add(Json.createObjectBuilder().add("text", systemInstruction))))
                .add("contents", Json.createArrayBuilder()
                        .add(Json.createObjectBuilder()
                                .add("role", "user")
                                .add("parts", Json.createArrayBuilder()
                                        .add(Json.createObjectBuilder().add("text", userPrompt)))));
        if (thinkingLevel != null) {
            body.add("generationConfig", Json.createObjectBuilder()
                    .add("thinkingConfig", Json.createObjectBuilder().add("thinkingLevel", thinkingLevel)));
        }
        return body.build().toString();
    }

    /** Convertit un statut HTTP d'erreur de Gemini en exception métier. */
    static void checkStatus(int status, String body) {
        if (status >= 200 && status < 300) {
            return;
        }
        String detail = errorMessage(body);
        LOG.log(Level.WARNING, "Gemini a répondu HTTP {0} : {1}", new Object[]{status, detail});
        if (status == 429) {
            throw new LlmQuotaExceededException(
                    "Quota Gemini dépassé, réessayez plus tard." + (detail.isEmpty() ? "" : " (" + detail + ")"));
        }
        throw new LlmException("Erreur de l'API Gemini (HTTP " + status + ")"
                + (detail.isEmpty() ? "." : " : " + detail));
    }

    /** Extrait le message d'une erreur Google ({"error":{"message":...}}), ou "" si absent. */
    private static String errorMessage(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        try (JsonReader reader = Json.createReader(new StringReader(body))) {
            JsonObject error = reader.readObject().getJsonObject("error");
            return error != null ? error.getString("message", "") : "";
        } catch (JsonException | ClassCastException e) {
            return "";
        }
    }

    /** Extrait le texte de candidates[0].content.parts[*].text. */
    static String extractText(String body) {
        JsonObject root;
        try (JsonReader reader = Json.createReader(new StringReader(body))) {
            root = reader.readObject();
        } catch (JsonException e) {
            throw new LlmException("Réponse de Gemini illisible (JSON invalide).", e);
        }

        JsonArray candidates = root.getJsonArray("candidates");
        if (candidates == null || candidates.isEmpty()) {
            String reason = "";
            JsonObject feedback = root.getJsonObject("promptFeedback");
            if (feedback != null && feedback.containsKey("blockReason")) {
                reason = " (blocage : " + feedback.getString("blockReason") + ")";
            }
            throw new LlmException("Gemini n'a renvoyé aucune traduction" + reason + ".");
        }

        JsonObject candidate = candidates.getJsonObject(0);
        StringBuilder text = new StringBuilder();
        JsonObject content = candidate.getJsonObject("content");
        if (content != null && content.containsKey("parts")) {
            for (JsonValue part : content.getJsonArray("parts")) {
                if (part instanceof JsonObject p && p.containsKey("text")) {
                    text.append(p.getString("text"));
                }
            }
        }
        if (text.isEmpty()) {
            String finish = candidate.getString("finishReason", "inconnue");
            throw new LlmException("Gemini a renvoyé une réponse vide (finishReason : " + finish + ").");
        }
        return text.toString();
    }
}
