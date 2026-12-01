package ma.darija.translator.llm;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Typed;
import jakarta.inject.Inject;
import ma.darija.translator.config.TranslatorConfig;
import ma.darija.translator.error.LlmException;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fournisseur LLM simulé ({@code LLM_PROVIDER=mock}) : aucun appel réseau, aucun quota consommé.
 * Traduit quelques phrases anglaises courantes ; pour tout autre texte, renvoie une réponse
 * clairement marquée {@code [mock]}. Simule un petit délai de réponse.
 */
@ApplicationScoped
@Typed(MockLlmClient.class)
public class MockLlmClient implements LlmClient {

    static final String MOCK_PREFIX = "[mock] ترجمة تجريبية : ";

    /**
     * Isolation bidirectionnelle Unicode (FIRST STRONG ISOLATE … POP DIRECTIONAL ISOLATE) : le texte d'origine,
     * souvent en anglais (LTR), est isolé du préfixe arabe (RTL). Sans cela, l'algorithme bidi mélange les deux
     * sens et les mots ou la ponctuation s'affichent dans le désordre.
     */
    static final String FSI = "⁨";
    static final String PDI = "⁩";

    /** Phrases connues (clé normalisée : minuscules, sans ponctuation finale ni espaces multiples). */
    static final Map<String, String> PHRASES = Map.ofEntries(
            Map.entry("hello", "السلام"),
            Map.entry("how are you", "كيداير؟"),
            Map.entry("hello, how are you today", "السلام، كيداير اليوم؟"),
            Map.entry("good morning", "صباح الخير"),
            Map.entry("thank you", "شكرا بزاف"),
            Map.entry("where is the train station", "فين كاينة لاگار؟"),
            Map.entry("what is your name", "شنو سميتك؟"),
            Map.entry("i don't understand", "ما فهمتش"),
            Map.entry("how much does this cost", "بشحال هادا؟"),
            Map.entry("see you tomorrow", "نتشوفو غدا")
    );

    private static final Pattern TEXT_TAG = Pattern.compile("<texte>\\R?(.*?)\\R?</texte>", Pattern.DOTALL);

    private Duration delay;

    /** Requis par CDI (proxy). */
    protected MockLlmClient() {
    }

    @Inject
    public MockLlmClient(TranslatorConfig config) {
        this(config.mockDelay());
    }

    public MockLlmClient(Duration delay) {
        this.delay = delay;
    }

    @Override
    public String generate(String systemInstruction, String userPrompt) {
        sleep();
        String text = extractSourceText(userPrompt);
        String known = PHRASES.get(normalize(text));
        return known != null ? known : MOCK_PREFIX + FSI + text + PDI;
    }

    /** Texte d'origine placé entre les balises {@code <texte>} par TranslationService ; sinon le prompt entier. */
    static String extractSourceText(String userPrompt) {
        if (userPrompt == null) {
            return "";
        }
        Matcher m = TEXT_TAG.matcher(userPrompt);
        return (m.find() ? m.group(1) : userPrompt).strip();
    }

    static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT)
                .replace('’', '\'')
                .replaceAll("\\s+", " ")
                .replaceAll("[\\s.!?¿¡]+$", "")
                .strip();
    }

    private void sleep() {
        if (delay.isZero() || delay.isNegative()) {
            return;
        }
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Traduction simulée interrompue.", e);
        }
    }

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public String modelName() {
        return "mock-darija";
    }

    @Override
    public boolean isConfigured() {
        return true;
    }
}
