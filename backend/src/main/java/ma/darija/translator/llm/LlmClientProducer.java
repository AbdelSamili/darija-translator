package ma.darija.translator.llm;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import ma.darija.translator.config.TranslatorConfig;

import java.util.Locale;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Produit le {@link LlmClient} actif selon {@code LLM_PROVIDER} : groq (défaut), gemini ou mock.
 * Au démarrage de l'application, affiche le fournisseur choisi et prévient si sa clé API manque.
 */
@ApplicationScoped
public class LlmClientProducer {

    private static final Logger LOG = Logger.getLogger(LlmClientProducer.class.getName());

    @Produces
    @ApplicationScoped
    LlmClient llmClient(TranslatorConfig config, Instance<GroqClient> groq, Instance<GeminiClient> gemini,
                        Instance<MockLlmClient> mock) {
        LlmClient client = select(config.llmProvider(), groq::get, gemini::get, mock::get);
        switch (client.providerName()) {
            case "groq" -> {
                String effort = config.groqReasoningEffort();
                LOG.info("Groq : délai max d'un appel " + config.groqTimeout().toSeconds()
                        + " s (GROQ_TIMEOUT_SECONDS), reasoning_effort "
                        + (effort == null ? "non envoyé" : "\"" + effort + "\"") + " (GROQ_REASONING_EFFORT), "
                        + "max_completion_tokens " + config.groqMaxTokens() + " (GROQ_MAX_TOKENS)");
            }
            case "gemini" -> {
                String thinking = config.geminiThinkingLevel();
                LOG.info("Gemini : délai max d'un appel " + config.geminiTimeout().toSeconds()
                        + " s (GEMINI_TIMEOUT_SECONDS), raisonnement "
                        + (thinking == null ? "par défaut du modèle" : "\"" + thinking + "\"")
                        + " (GEMINI_THINKING_LEVEL)");
            }
            default -> {
            }
        }
        return client;
    }

    /** Crée le client dès le démarrage, pour signaler tout de suite une clé manquante (et non à la 1re requête). */
    void onStartup(@Observes @Initialized(ApplicationScoped.class) Object event, LlmClient client) {
        String warning = missingKeyWarning(client);
        if (warning != null) {
            LOG.warning(warning);
        }
    }

    /** Message d'avertissement si le fournisseur actif n'a pas sa clé, sinon {@code null}. */
    static String missingKeyWarning(LlmClient client) {
        if (client.isConfigured()) {
            return null;
        }
        String variable = switch (client.providerName()) {
            case "groq" -> "GROQ_API_KEY";
            case "gemini" -> "GEMINI_API_KEY";
            default -> "la clé API";
        };
        return "Fournisseur LLM " + client.providerName() + " : " + variable + " n'est pas définie. "
                + "POST /api/translate renverra 503 (LLM_NOT_CONFIGURED). Faites \"set " + variable
                + "=votre-cle\" dans cette fenêtre cmd puis relancez le serveur (ou \"set LLM_PROVIDER=mock\").";
    }

    static LlmClient select(String provider, Supplier<? extends LlmClient> groq,
                            Supplier<? extends LlmClient> gemini, Supplier<? extends LlmClient> mock) {
        LlmClient client = switch (provider == null ? "groq" : provider.trim().toLowerCase(Locale.ROOT)) {
            case "", "groq" -> groq.get();
            case "gemini" -> gemini.get();
            case "mock" -> mock.get();
            default -> throw new IllegalStateException(
                    "LLM_PROVIDER doit valoir \"groq\", \"gemini\" ou \"mock\" (reçu : \"" + provider + "\").");
        };
        LOG.info("Fournisseur LLM actif : " + client.providerName() + " (modèle " + client.modelName() + ")");
        return client;
    }
}
