package ma.darija.translator.llm;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmClientProducerTest {

    /** Faux fournisseur : un mock qui se présente sous un autre nom, avec ou sans clé. */
    private static LlmClient fake(String name, boolean configured) {
        return new MockLlmClient(Duration.ZERO) {
            @Override
            public String providerName() {
                return name;
            }

            @Override
            public boolean isConfigured() {
                return configured;
            }
        };
    }

    private final Supplier<LlmClient> groq = () -> fake("groq", true);
    private final Supplier<LlmClient> gemini = () -> fake("gemini", true);
    private final Supplier<LlmClient> mock = () -> new MockLlmClient(Duration.ZERO);

    private String provider(String value) {
        return LlmClientProducer.select(value, groq, gemini, mock).providerName();
    }

    @Test
    void groqParDefaut() {
        assertEquals("groq", provider(null));
        assertEquals("groq", provider(""));
        assertEquals("groq", provider("groq"));
        assertEquals("groq", provider(" GROQ "));
    }

    @Test
    void geminiEnOption() {
        assertEquals("gemini", provider("gemini"));
        assertEquals("gemini", provider("GEMINI"));
    }

    @Test
    void mockSelectionne() {
        assertEquals("mock", provider("mock"));
        assertEquals("mock", provider(" MOCK "));
        assertInstanceOf(MockLlmClient.class, LlmClientProducer.select("mock", groq, gemini, mock));
    }

    @Test
    void valeurInconnueRefusee() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> provider("openai"));
        assertTrue(e.getMessage().contains("LLM_PROVIDER"));
        assertTrue(e.getMessage().contains("groq"));
    }

    @Test
    void avertissementSiLaCleManque() {
        String warning = LlmClientProducer.missingKeyWarning(fake("groq", false));
        assertTrue(warning.contains("GROQ_API_KEY"), warning);
        assertTrue(warning.contains("503"), warning);
        assertTrue(LlmClientProducer.missingKeyWarning(fake("gemini", false)).contains("GEMINI_API_KEY"));
        assertNull(LlmClientProducer.missingKeyWarning(fake("groq", true)));
        assertNull(LlmClientProducer.missingKeyWarning(new MockLlmClient(Duration.ZERO)));
    }
}
