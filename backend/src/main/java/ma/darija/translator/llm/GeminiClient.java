package ma.darija.translator.llm;

import jakarta.enterprise.context.ApplicationScoped;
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
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Client de l'API Google Gemini (endpoint REST {@code models/{model}:generateContent}).
 * La clé est lue depuis {@code GEMINI_API_KEY} et envoyée dans l'en-tête {@code x-goog-api-key}.
 */
@ApplicationScoped
public class GeminiClient implements LlmClient {

    private static final Logger LOG = Logger.getLogger(GeminiClient.class.getName());
    private static final int MAX_RETRIES = 2;
    private static final long RETRY_DELAY_MS = 1000;

    private TranslatorConfig config;
    private HttpClient httpClient;

    /** Requis par CDI (proxy). */
    protected GeminiClient() {
    }

    @Inject
    public GeminiClient(TranslatorConfig config) {
        this(config, HttpClient.newBuilder()
                .connectTimeout(config.geminiTimeout())
                .build());
    }

    GeminiClient(TranslatorConfig config, HttpClient httpClient) {
        this.config = config;
        this.httpClient = httpClient;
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

        HttpResponse<String> response;
        int attempt = 0;
        try {
            while (true) {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (!isTransient(response.statusCode()) || attempt >= MAX_RETRIES) {
                    break;
                }
                attempt++;
                LOG.log(Level.INFO, "Gemini indisponible (HTTP {0}), nouvelle tentative {1}/{2}",
                        new Object[]{response.statusCode(), attempt, MAX_RETRIES});
                Thread.sleep(RETRY_DELAY_MS * attempt);
            }
        } catch (HttpTimeoutException e) {
            throw new LlmException("Gemini n'a pas répondu à temps.", e);
        } catch (IOException e) {
            throw new LlmException("Impossible de joindre l'API Gemini : " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Appel à Gemini interrompu.", e);
        }

        checkStatus(response.statusCode(), response.body());
        return extractText(response.body());
    }

    /** Erreurs temporaires côté Google (surcharge) : on réessaie. Le 429 (quota) n'est pas réessayé. */
    static boolean isTransient(int status) {
        return status == 500 || status == 503;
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
