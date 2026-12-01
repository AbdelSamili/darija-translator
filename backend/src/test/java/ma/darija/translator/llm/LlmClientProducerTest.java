package ma.darija.translator.llm;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmClientProducerTest {

    private final Supplier<LlmClient> gemini = () -> new MockLlmClient(Duration.ZERO) {
        @Override
        public String providerName() {
            return "gemini";
        }
    };
    private final Supplier<LlmClient> mock = () -> new MockLlmClient(Duration.ZERO);

    private String provider(String value) {
        return LlmClientProducer.select(value, gemini, mock).providerName();
    }

    @Test
    void mockSelectionne() {
        assertTrue(provider("mock").equals("mock"));
        assertTrue(provider(" MOCK ").equals("mock"));
        assertInstanceOf(MockLlmClient.class, LlmClientProducer.select("mock", gemini, mock));
    }

    @Test
    void geminiParDefaut() {
        assertTrue(provider(null).equals("gemini"));
        assertTrue(provider("").equals("gemini"));
        assertTrue(provider("gemini").equals("gemini"));
        assertTrue(provider("GEMINI").equals("gemini"));
    }

    @Test
    void valeurInconnueRefusee() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> provider("openai"));
        assertTrue(e.getMessage().contains("LLM_PROVIDER"));
    }
}
