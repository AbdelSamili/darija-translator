package ma.darija.translator.config;

import jakarta.enterprise.context.ApplicationScoped;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Map;
import java.util.Properties;

/**
 * Configuration du service : variables d'environnement d'abord, puis valeurs par défaut
 * de {@code translator.properties}.
 */
@ApplicationScoped
public class TranslatorConfig {

    private static final String RESOURCE = "/translator.properties";

    private final Map<String, String> env;
    private final Properties defaults;

    public TranslatorConfig() {
        this(System.getenv(), loadDefaults());
    }

    /** Constructeur pour les tests. */
    public TranslatorConfig(Map<String, String> env, Properties defaults) {
        this.env = env;
        this.defaults = defaults;
    }

    private static Properties loadDefaults() {
        Properties p = new Properties();
        try (InputStream in = TranslatorConfig.class.getResourceAsStream(RESOURCE)) {
            if (in != null) {
                p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Impossible de lire " + RESOURCE, e);
        }
        return p;
    }

    private String value(String envName, String propertyName, String fallback) {
        String fromEnv = env.get(envName);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv.trim();
        }
        return defaults.getProperty(propertyName, fallback).trim();
    }

    /** Clé API Gemini, ou {@code null} si absente. */
    public String geminiApiKey() {
        String key = env.get("GEMINI_API_KEY");
        return (key == null || key.isBlank()) ? null : key.trim();
    }

    public String geminiModel() {
        return value("GEMINI_MODEL", "gemini.model", "");
    }

    public String geminiBaseUrl() {
        return value("GEMINI_BASE_URL", "gemini.baseUrl",
                "https://generativelanguage.googleapis.com/v1beta");
    }

    public Duration geminiTimeout() {
        return Duration.ofSeconds(Long.parseLong(value("GEMINI_TIMEOUT_SECONDS", "gemini.timeout.seconds", "30")));
    }

    /**
     * Niveau de raisonnement (thinking) demandé à Gemini : {@code thinkingConfig.thinkingLevel}.
     * Une traduction n'a pas besoin de raisonner : on demande le niveau le plus bas accepté par le modèle.
     * {@code none} (ou {@code off}) : aucun {@code thinkingConfig} n'est envoyé (défaut du modèle).
     *
     * @return le niveau, ou {@code null} s'il ne faut rien envoyer
     */
    public String geminiThinkingLevel() {
        String level = value("GEMINI_THINKING_LEVEL", "gemini.thinkingLevel", "low").toLowerCase(java.util.Locale.ROOT);
        return (level.isEmpty() || level.equals("none") || level.equals("off")) ? null : level;
    }

    /** Clé API Groq, ou {@code null} si absente. Lue uniquement depuis l'environnement (jamais d'un fichier). */
    public String groqApiKey() {
        String key = env.get("GROQ_API_KEY");
        return (key == null || key.isBlank()) ? null : key.trim();
    }

    public String groqModel() {
        return value("GROQ_MODEL", "groq.model", "openai/gpt-oss-120b");
    }

    /** URL de base de l'API compatible OpenAI de Groq (les tests la pointent vers un serveur local simulé). */
    public String groqBaseUrl() {
        String url = value("GROQ_BASE_URL", "groq.baseUrl", "https://api.groq.com/openai/v1");
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** Délai max d'UN appel HTTP à Groq. */
    public Duration groqTimeout() {
        return Duration.ofSeconds(Long.parseLong(value("GROQ_TIMEOUT_SECONDS", "groq.timeout.seconds", "15")));
    }

    /**
     * {@code reasoning_effort} envoyé à Groq (low / medium / high pour gpt-oss).
     * {@code none} (ou {@code off}) : le paramètre n'est pas envoyé (modèle qui ne l'accepte pas).
     *
     * @return le niveau, ou {@code null} s'il ne faut rien envoyer
     */
    public String groqReasoningEffort() {
        String level = value("GROQ_REASONING_EFFORT", "groq.reasoningEffort", "low").toLowerCase(java.util.Locale.ROOT);
        return (level.isEmpty() || level.equals("none") || level.equals("off")) ? null : level;
    }

    /** {@code max_completion_tokens} : jetons de la réponse, raisonnement compris. */
    public int groqMaxTokens() {
        return Integer.parseInt(value("GROQ_MAX_TOKENS", "groq.maxTokens", "2048"));
    }

    public double groqTemperature() {
        return Double.parseDouble(value("GROQ_TEMPERATURE", "groq.temperature", "0.2"));
    }

    /** Délai avant l'unique nouvelle tentative sur 503. */
    public Duration groqRetryDelay() {
        return Duration.ofMillis(Long.parseLong(value("GROQ_RETRY_DELAY_MS", "groq.retry.delayMs", "1000")));
    }

    public int maxTextLength() {
        return Integer.parseInt(value("TRANSLATION_MAX_LENGTH", "translation.maxLength", "2000"));
    }

    /** Fournisseur LLM actif : "groq" (défaut), "gemini" ou "mock". */
    public String llmProvider() {
        return value("LLM_PROVIDER", "llm.provider", "groq").toLowerCase(java.util.Locale.ROOT);
    }

    /** Délai simulé par le client mock. */
    public Duration mockDelay() {
        return Duration.ofMillis(Long.parseLong(value("MOCK_DELAY_MS", "mock.delayMs", "300")));
    }

    /** Délai avant l'unique nouvelle tentative sur 503. */
    public Duration geminiRetryDelay() {
        return Duration.ofMillis(Long.parseLong(value("GEMINI_RETRY_DELAY_MS", "gemini.retry.delayMs", "2000")));
    }

    /** Nombre max de traductions en cache (0 = cache désactivé). */
    public int cacheMaxEntries() {
        return Integer.parseInt(value("CACHE_MAX_ENTRIES", "cache.maxEntries", "500"));
    }

    /** Valeur brute d'une variable d'environnement, ou {@code null} si absente ou vide. */
    public String env(String name) {
        String v = env.get(name);
        return (v == null || v.isBlank()) ? null : v.trim();
    }

    /** Utilisateur principal (rôle translator) : TRANSLATOR_USER. */
    public String translatorUser() {
        return env("TRANSLATOR_USER");
    }

    /** Hash PBKDF2 du mot de passe de l'utilisateur principal : TRANSLATOR_PASSWORD_HASH. */
    public String translatorPasswordHash() {
        return env("TRANSLATOR_PASSWORD_HASH");
    }

    /** Chemin facultatif d'un fichier d'utilisateurs : TRANSLATOR_USERS_FILE. */
    public String usersFile() {
        return env("TRANSLATOR_USERS_FILE");
    }

    /** Origines CORS autorisées (motifs séparés par des virgules, '*' = joker). */
    public String corsAllowedOrigins() {
        return value("CORS_ALLOWED_ORIGINS", "cors.allowedOrigins",
                "chrome-extension://*,http://localhost:*,http://127.0.0.1:*");
    }
}
