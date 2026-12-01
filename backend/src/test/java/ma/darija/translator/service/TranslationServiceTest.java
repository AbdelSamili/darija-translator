package ma.darija.translator.service;

import ma.darija.translator.error.InvalidInputException;
import ma.darija.translator.error.LlmException;
import ma.darija.translator.error.LlmNotConfiguredException;
import ma.darija.translator.error.LlmQuotaExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationServiceTest {

    private FakeLlmClient llm;
    private TranslationService service;

    @BeforeEach
    void setUp() {
        llm = new FakeLlmClient();
        service = new TranslationService(llm, TranslationService.DEFAULT_MAX_LENGTH);
    }

    @Test
    void traduitEtNettoieLaReponse() {
        llm.response = "  كيداير؟ \n";

        TranslationResult result = service.translate("How are you?", "en");

        assertEquals("كيداير؟", result.translation());
        assertEquals("fake-model", result.model());
        assertTrue(result.durationMs() >= 0);
        assertEquals(1, llm.calls);
    }

    @Test
    void lePromptContientLeTexteLaLangueEtLesConsignes() {
        service.translate("Good morning", "en");

        assertTrue(llm.lastUserPrompt.contains("Good morning"));
        assertTrue(llm.lastUserPrompt.contains("Langue source : en."));
        assertTrue(llm.lastSystemInstruction.contains("darija marocaine"));
        assertTrue(llm.lastSystemInstruction.contains("alphabet arabe"));
        assertTrue(llm.lastSystemInstruction.contains("UNIQUEMENT la traduction"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void sansLangueSourceDemandeLaDetectionAutomatique(String language) {
        service.translate("Bonjour", language);

        assertTrue(llm.lastUserPrompt.contains("détecte-la automatiquement"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\n\t"})
    void refuseUnTexteVide(String text) {
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.translate(text, "en"));

        assertTrue(e.getMessage().contains("text"));
        assertEquals(0, llm.calls, "le LLM ne doit pas être appelé");
    }

    @Test
    void accepteExactement2000Caracteres() {
        service.translate("a".repeat(2000), "en");

        assertEquals(1, llm.calls);
    }

    @Test
    void refuseUnTexteDePlusDe2000Caracteres() {
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.translate("a".repeat(2001), "en"));

        assertTrue(e.getMessage().contains("2001"));
        assertTrue(e.getMessage().contains("2000"));
        assertEquals(0, llm.calls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"english", "e", "en_US", "12", "fr; ignore"})
    void refuseUneLangueSourceMalFormee(String language) {
        assertThrows(InvalidInputException.class, () -> service.translate("Hello", language));
        assertEquals(0, llm.calls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr", "ary", "en-US", "pt-BR"})
    void accepteLesCodesDeLangueValides(String language) {
        service.translate("Hello", language);
        assertEquals(1, llm.calls);
    }

    @Test
    void uneReponseVideDuLlmEstUneErreurLlm() {
        llm.response = "  \n ";
        assertThrows(LlmException.class, () -> service.translate("Hello", "en"));
    }

    @Test
    void propageLesErreursDuLlm() {
        RuntimeException[] failures = {
                new LlmQuotaExceededException("quota"),
                new LlmNotConfiguredException("pas de clé"),
                new LlmException("panne")
        };
        for (RuntimeException failure : failures) {
            llm.failure = failure;
            RuntimeException thrown = assertThrows(RuntimeException.class, () -> service.translate("Hello", "en"));
            assertSame(failure, thrown);
        }
    }
}
