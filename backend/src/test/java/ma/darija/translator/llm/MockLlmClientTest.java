package ma.darija.translator.llm;

import ma.darija.translator.service.TranslationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockLlmClientTest {

    private final MockLlmClient mock = new MockLlmClient(Duration.ZERO);

    /** Prompt construit exactement comme en production. */
    private String translate(String text) {
        return mock.generate("consigne", TranslationServiceAccess.prompt(text, "en"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Good morning|صباح الخير",
            "good morning!|صباح الخير",
            "  GOOD   MORNING.  |صباح الخير",
            "How are you?|كيداير؟",
            "Where is the train station?|فين كاينة لاگار؟",
            "I don’t understand|ما فهمتش",
            "Hello, how are you today?|السلام، كيداير اليوم؟"
    })
    void traduitLesPhrasesConnues(String text, String expected) {
        assertEquals(expected, translate(text));
    }

    @Test
    void leDictionnaireContientEntre5Et10Phrases() {
        assertTrue(MockLlmClient.PHRASES.size() >= 5 && MockLlmClient.PHRASES.size() <= 10);
    }

    @Test
    void texteInconnuMarqueCommeSimule() {
        String r = translate("The weather is nice in Rabat");
        assertTrue(r.startsWith("[mock]"), r);
        assertTrue(r.endsWith("The weather is nice in Rabat" + MockLlmClient.PDI), r);
    }

    @Test
    void texteInconnuIsoleAvecFsiEtPdi() {
        String r = translate("Hello there, friend!");
        assertEquals(MockLlmClient.MOCK_PREFIX + "⁨Hello there, friend!⁩", r);
        assertEquals(1, r.chars().filter(c -> c == 0x2068).count());
        assertEquals(1, r.chars().filter(c -> c == 0x2069).count());
    }

    @Test
    void phrasesConnuesSansCaracteresDIsolation() {
        String r = translate("Good morning");
        assertTrue(r.indexOf(0x2068) < 0 && r.indexOf(0x2069) < 0, r);
    }

    @Test
    void texteMultiligneExtraitEnEntier() {
        assertEquals("ligne 1\nligne 2", MockLlmClient.extractSourceText(
                TranslationServiceAccess.prompt("ligne 1\nligne 2", null)));
    }

    @Test
    void fournisseurEtModele() {
        assertEquals("mock", mock.providerName());
        assertEquals("mock-darija", mock.modelName());
        assertTrue(mock.isConfigured());
    }

    @Test
    void simuleUnDelai() {
        MockLlmClient slow = new MockLlmClient(Duration.ofMillis(120));
        long start = System.nanoTime();
        slow.generate("consigne", "<texte>\nhello\n</texte>");
        assertTrue((System.nanoTime() - start) / 1_000_000 >= 100);
    }

    /** Accès au prompt réel de TranslationService (méthode package-private d'un autre package). */
    static final class TranslationServiceAccess {
        static String prompt(String text, String language) {
            String[] captured = new String[1];
            LlmClient capture = new LlmClient() {
                public String generate(String s, String u) { captured[0] = u; return "ok"; }
                public String providerName() { return "capture"; }
                public String modelName() { return "capture"; }
                public boolean isConfigured() { return true; }
            };
            new TranslationService(capture, 2000).translate(text, language);
            return captured[0];
        }
    }
}
