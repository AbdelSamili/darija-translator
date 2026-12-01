package ma.darija.translator.llm;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import ma.darija.translator.config.TranslatorConfig;

import java.util.function.Supplier;
import java.util.logging.Logger;

/** Produit le {@link LlmClient} actif selon {@code LLM_PROVIDER} (gemini par défaut, ou mock). */
@ApplicationScoped
public class LlmClientProducer {

    private static final Logger LOG = Logger.getLogger(LlmClientProducer.class.getName());

    @Produces
    @ApplicationScoped
    LlmClient llmClient(TranslatorConfig config, Instance<GeminiClient> gemini, Instance<MockLlmClient> mock) {
        LlmClient client = select(config.llmProvider(), gemini::get, mock::get);
        if ("gemini".equals(client.providerName())) {
            String thinking = config.geminiThinkingLevel();
            LOG.info("Gemini : délai max d'un appel " + config.geminiTimeout().toSeconds()
                    + " s (GEMINI_TIMEOUT_SECONDS), raisonnement "
                    + (thinking == null ? "par défaut du modèle" : "\"" + thinking + "\"")
                    + " (GEMINI_THINKING_LEVEL)");
        }
        return client;
    }

    static LlmClient select(String provider, Supplier<? extends LlmClient> gemini, Supplier<? extends LlmClient> mock) {
        LlmClient client = switch (provider == null ? "gemini" : provider.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "", "gemini" -> gemini.get();
            case "mock" -> mock.get();
            default -> throw new IllegalStateException(
                    "LLM_PROVIDER doit valoir \"gemini\" ou \"mock\" (reçu : \"" + provider + "\").");
        };
        LOG.info("Fournisseur LLM actif : " + client.providerName() + " (modèle " + client.modelName() + ")");
        return client;
    }
}
