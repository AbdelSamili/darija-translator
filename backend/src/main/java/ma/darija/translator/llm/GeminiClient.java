package ma.darija.translator.llm;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Typed;
import jakarta.inject.Inject;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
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
                        buildRequestBody(systemInstruction, userPrompt), StandardCharsets.UTF_8))
                .build();

        RawResponse response;
        try {
            response = transport.send(request);
            for (int retry = 1; retry <= MAX_RETRIES && isTransient(response.status()); retry++) {
                LOG.log(Level.INFO, "Gemini surchargé (HTTP 503), nouvelle tentative dans {0} ms",
                        retryDelay.toMillis());
                Thread.sleep(retryDelay.toMillis());
                response = transport.send(request);
            }
        } catch (HttpTimeoutException e) {
            throw new LlmException("Gemini n'a pas répondu à temps.", e);
        } catch (IOException e) {
            throw new LlmException("Impossible de joindre l'API Gemini : " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Appel à Gemini interrompu.", e);
        }

        checkStatus(response.status(), response.body());
        return extractText(response.body());
    }

    /** Seule la surcharge passagère (503) justifie une nouvelle tentative ; jamais le 429 (quota). */
    static boolean isTransient(int status) {
        return status == 503;
    }

    /** Construit le corps JSON de la requête generateContent. */
    static String buildRequestBody(String systemInstruction, String userPrompt) {
        JsonObject body = Json.createObjectBuilder()
                .add("systemInstruction", Json.createObjectBuilder()
                        .add("parts", Json.createArrayBuilder()
                                .add(Json.createObjectBuilder().add("text", systemInstruction))))
                .add("contents", Json.createArrayBuilder()
                        .add(Json.createObjectBuilder()
                                .add("role", "user")
                                .add("parts", Json.createArrayBuilder()
                                        .add(Json.createObjectBuilder().add("text", userPrompt)))))
                .build();
        return body.toString();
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
