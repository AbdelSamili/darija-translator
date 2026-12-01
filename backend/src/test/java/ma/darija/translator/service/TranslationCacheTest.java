package ma.darija.translator.service;

import ma.darija.translator.error.LlmException;
import ma.darija.translator.error.LlmQuotaExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationCacheTest {

    private FakeLlmClient llm;
    private TranslationService service;

    @BeforeEach
    void setUp() {
        llm = new FakeLlmClient();
        service = new TranslationService(llm, TranslationService.DEFAULT_MAX_LENGTH, new TranslationCache(100));
    }

    @Test
    void memeTexteEtMemeLangueServiDepuisLeCache() {
        TranslationResult first = service.translate("Good morning", "en");
        TranslationResult second = service.translate("Good morning", "en");

        assertFalse(first.cached());
        assertTrue(second.cached());
        assertEquals(first.translation(), second.translation());
        assertEquals(1, llm.calls, "le LLM ne doit être appelé qu'une fois");
    }

    @Test
    void langueDifferenteNouvelAppel() {
        service.translate("Good morning", "en");
        service.translate("Good morning", "fr");
        assertEquals(2, llm.calls);
    }

    @Test
    void casseDeLaLangueEtDetectionAutoNormalisees() {
        service.translate("Hello", "en");
        service.translate("Hello", "EN");
        service.translate("Bonjour", null);
        service.translate("Bonjour", "  ");
        service.translate("  Bonjour  ", null);
        assertEquals(2, llm.calls);
    }

    @Test
    void lesErreursNeSontPasMisesEnCache() {
        llm.failure = new LlmQuotaExceededException("quota");
        assertThrows(LlmException.class, () -> service.translate("Hello", "en"));

        llm.failure = null;
        TranslationResult r = service.translate("Hello", "en");
        assertFalse(r.cached());
        assertEquals(2, llm.calls);
    }

    @Test
    void tailleLimiteeAvecEvictionLru() {
        TranslationCache cache = new TranslationCache(2);
        cache.put("a", "1");
        cache.put("b", "2");
        cache.get("a");          // "a" devient la plus récemment utilisée
        cache.put("c", "3");     // "b" est évincée

        assertEquals(2, cache.size());
        assertTrue(cache.get("a").isPresent());
        assertFalse(cache.get("b").isPresent());
        assertTrue(cache.get("c").isPresent());
    }

    @Test
    void tailleZeroDesactiveLeCache() {
        TranslationService noCache = new TranslationService(llm, 2000, new TranslationCache(0));
        noCache.translate("Hello", "en");
        noCache.translate("Hello", "en");
        assertEquals(2, llm.calls);
    }

    @Test
    void laCleDistingueFournisseurEtModele() {
        assertFalse(TranslationCache.key("mock", "m", "en", "x").equals(TranslationCache.key("gemini", "m", "en", "x")));
        assertFalse(TranslationCache.key("gemini", "a", "en", "x").equals(TranslationCache.key("gemini", "b", "en", "x")));
    }
}
