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
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import ma.darija.translator.config.TranslatorConfig;
import ma.darija.translator.error.LlmException;
import ma.darija.translator.error.LlmNotConfiguredException;
import ma.darija.translator.error.LlmQuotaExceededException;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * Client de l'API Groq, compatible OpenAI : {@code POST {GROQ_BASE_URL}/chat/completions}.
 * La clé est lue uniquement depuis {@code GROQ_API_KEY} et envoyée dans l'en-tête
 * {@code Authorization: Bearer …} ; elle n'est jamais journalisée.
 *
 * <p>Requête : message {@code system} (consigne de traduction) + message {@code user} (texte entre balises),
 * {@code temperature} basse, {@code max_completion_tokens}, {@code reasoning_effort} réduit (une traduction n'a
 * pas besoin de raisonner). Réponse : {@code choices[0].message.content}.
 *
 * <p>Erreurs : 401 (clé refusée) → {@link LlmNotConfiguredException} (HTTP 503 côté service, jamais 401, qui
 * serait confondu par les clients avec des identifiants Basic incorrects) ; 429 → {@link LlmQuotaExceededException}
 * avec le délai {@code Retry-After} ; délai dépassé, 5xx et autres → {@link LlmException} (HTTP 502).
 * Une seule nouvelle tentative, uniquement sur 503 ; jamais sur 429.
 *
 * <p>{@code @Typed} : ce bean n'est pas injectable comme {@link LlmClient} ; c'est
 * {@link LlmClientProducer} qui choisit le fournisseur actif.
 */
@ApplicationScoped
@Typed(GroqClient.class)
public class GroqClient implements LlmClient {

    private static final Logger LOG = Logger.getLogger(GroqClient.class.getName());
    static final int MAX_RETRIES = 1;

    private TranslatorConfig config;
    private HttpClient http;
    private Duration timeout;
    private Duration retryDelay;

    /** Requis par CDI (proxy). */
    protected GroqClient() {
    }

    @Inject
    public GroqClient(TranslatorConfig config) {
        this(config, HttpClient.newBuilder().connectTimeout(config.groqTimeout()).build(),
                config.groqTimeout(), config.groqRetryDelay());
    }

    /** Pour les tests : client HTTP, délai et attente avant nouvelle tentative choisis. */
    GroqClient(TranslatorConfig config, HttpClient http, Duration timeout, Duration retryDelay) {
        this.config = config;
        this.http = http;
        this.timeout = timeout;
        this.retryDelay = retryDelay;
    }

    @Override
    public String providerName() {
        return "groq";
    }

    @Override
    public String modelName() {
        return config.groqModel();
    }

    @Override
    public boolean isConfigured() {
        return config.groqApiKey() != null;
    }

    @Override
    public String generate(String systemInstruction, String userPrompt) {
        String apiKey = config.groqApiKey();
        if (apiKey == null) {
            throw new LlmNotConfiguredException(
                    "La clé API Groq est absente : définissez la variable d'environnement GROQ_API_KEY "
                            + "(clé gratuite sur https://console.groq.com/keys), puis redémarrez le serveur.");
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(config.groqBaseUrl() + "/chat/completions"))
                .timeout(timeout)
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(buildRequestBody(systemInstruction, userPrompt),
                        StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = timedSend(request, 1);
            for (int retry = 1; retry <= MAX_RETRIES && isTransient(response.statusCode()); retry++) {
                LOG.log(Level.INFO, "Groq surchargé (HTTP 503), nouvelle tentative dans {0} ms",
                        Long.toString(retryDelay.toMillis()));
                Thread.sleep(retryDelay.toMillis());
                response = timedSend(request, retry + 1);
            }
        } catch (HttpTimeoutException e) {
            throw new LlmException("Groq n'a pas répondu à temps (délai max : " + timeout.toSeconds()
                    + " s, réglable avec GROQ_TIMEOUT_SECONDS).", e);
        } catch (IOException e) {
            throw new LlmException("Impossible de joindre l'API Groq : " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Appel à Groq interrompu.", e);
        }

        checkStatus(response.statusCode(), response.body(),
                response.headers().firstValue("Retry-After").orElse(null));
        return extractText(response.body());
    }

    /** Envoie la requête et journalise le temps de réponse (sans jamais écrire la clé ni les en-têtes). */
    private HttpResponse<String> timedSend(HttpRequest request, int attempt) throws IOException, InterruptedException {
        long start = System.nanoTime();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            LOG.log(Level.INFO, "Appel Groq (modèle {0}, tentative {1}) : HTTP {2} en {3} ms",
                    new Object[]{modelName(), attempt, response.statusCode(), elapsedMillis(start)});
            return response;
        } catch (HttpTimeoutException e) {
            LOG.log(Level.WARNING, "Appel Groq (modèle {0}, tentative {1}) : pas de réponse après {2} ms "
                            + "(délai max GROQ_TIMEOUT_SECONDS = {3} s)",
                    new Object[]{modelName(), attempt, elapsedMillis(start), timeout.toSeconds()});
            throw e;
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Appel Groq (modèle {0}, tentative {1}) : échec réseau après {2} ms : {3}",
                    new Object[]{modelName(), attempt, elapsedMillis(start), e.getMessage()});
            throw e;
        }
    }

    private static String elapsedMillis(long startNanos) {
        return Long.toString((System.nanoTime() - startNanos) / 1_000_000);
    }

    /** Seule la surcharge passagère (503) justifie une nouvelle tentative ; jamais le 429 (quota). */
    static boolean isTransient(int status) {
        return status == 503;
    }

    /** Corps JSON de la requête chat/completions. */
    String buildRequestBody(String systemInstruction, String userPrompt) {
        JsonObjectBuilder body = Json.createObjectBuilder()
                .add("model", modelName())
                .add("messages", Json.createArrayBuilder()
                        .add(Json.createObjectBuilder().add("role", "system").add("content", systemInstruction))
                        .add(Json.createObjectBuilder().add("role", "user").add("content", userPrompt)))
                .add("temperature", config.groqTemperature())
                .add("max_completion_tokens", config.groqMaxTokens())
                .add("stream", false);
        String effort = config.groqReasoningEffort();
        if (effort != null) {
            body.add("reasoning_effort", effort);
        }
        return body.build().toString();
    }

    /** Convertit un statut HTTP d'erreur de Groq en exception métier. */
    static void checkStatus(int status, String body, String retryAfterHeader) {
        if (status >= 200 && status < 300) {
            return;
        }
        String detail = errorMessage(body);
        LOG.log(Level.WARNING, "Groq a répondu HTTP {0} : {1}", new Object[]{status, detail});
        String suffix = detail.isEmpty() ? "" : " (" + detail + ")";
        if (status == 401) {
            throw new LlmNotConfiguredException(
                    "Groq a refusé la clé API (HTTP 401) : vérifiez la variable GROQ_API_KEY." + suffix);
        }
        if (status == 429) {
            Long retryAfter = parseRetryAfter(retryAfterHeader);
            throw new LlmQuotaExceededException("Quota Groq dépassé, réessayez "
                    + (retryAfter != null ? "dans " + retryAfter + " s." : "plus tard.") + suffix, retryAfter);
        }
        if (status >= 500) {
            throw new LlmException("Groq est indisponible (HTTP " + status + "), réessayez." + suffix);
        }
        throw new LlmException("Erreur de l'API Groq (HTTP " + status + ")" + (detail.isEmpty() ? "." : " : " + detail));
    }

    /** Délai {@code Retry-After} en secondes (entier ou décimal, arrondi au-dessus), ou {@code null}. */
    static Long parseRetryAfter(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            long seconds = new BigDecimal(header.trim()).setScale(0, RoundingMode.CEILING).longValueExact();
            return seconds >= 0 ? seconds : null;
        } catch (NumberFormatException | ArithmeticException e) {
            return null; // format date HTTP ou valeur illisible : délai inconnu
        }
    }

    /** Message d'une erreur au format OpenAI ({"error":{"message":...}}), ou "" si absent. */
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

    /** Extrait {@code choices[0].message.content}. */
    static String extractText(String body) {
        JsonObject root;
        try (JsonReader reader = Json.createReader(new StringReader(body == null ? "" : body))) {
            root = reader.readObject();
        } catch (JsonException e) {
            throw new LlmException("Réponse de Groq illisible (JSON invalide).", e);
        }

        JsonArray choices = root.get("choices") instanceof JsonArray a ? a : null;
        if (choices == null || choices.isEmpty() || !(choices.get(0) instanceof JsonObject choice)) {
            throw new LlmException("Groq n'a renvoyé aucune traduction (aucun choix dans la réponse).");
        }

        JsonObject message = choice.get("message") instanceof JsonObject m ? m : null;
        JsonValue content = message == null ? null : message.get("content");
        String text = content instanceof JsonString s ? s.getString() : "";
        if (text.isBlank()) {
            String finish = choice.get("finish_reason") instanceof JsonString f ? f.getString() : "inconnue";
            String hint = "length".equals(finish)
                    ? " ; limite de jetons atteinte, augmentez GROQ_MAX_TOKENS" : "";
            throw new LlmException("Groq a renvoyé une réponse vide (finish_reason : " + finish + hint + ").");
        }
        return text;
    }
}
