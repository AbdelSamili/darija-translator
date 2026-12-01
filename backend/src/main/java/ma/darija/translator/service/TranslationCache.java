package ma.darija.translator.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import ma.darija.translator.config.TranslatorConfig;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Cache LRU en mémoire des traductions réussies : même fournisseur, modèle, langue source et
 * texte = pas de nouvel appel au LLM. Taille limitée ({@code CACHE_MAX_ENTRIES}, 0 = désactivé).
 */
@ApplicationScoped
public class TranslationCache {

    private int maxEntries;
    private Map<String, String> entries;

    /** Requis par CDI (proxy). */
    protected TranslationCache() {
    }

    @Inject
    public TranslationCache(TranslatorConfig config) {
        this(config.cacheMaxEntries());
    }

    public TranslationCache(int maxEntries) {
        this.maxEntries = Math.max(0, maxEntries);
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > TranslationCache.this.maxEntries;
            }
        };
    }

    static String key(String provider, String model, String sourceLanguage, String text) {
        String lang = (sourceLanguage == null || sourceLanguage.isBlank())
                ? "auto" : sourceLanguage.trim().toLowerCase(Locale.ROOT);
        return provider + '\u0000' + model + '\u0000' + lang + '\u0000' + text.strip();
    }

    public synchronized Optional<String> get(String key) {
        return Optional.ofNullable(entries.get(key));
    }

    public synchronized void put(String key, String translation) {
        if (maxEntries > 0) {
            entries.put(key, translation);
        }
    }

    public synchronized int size() {
        return entries.size();
    }

    public int maxEntries() {
        return maxEntries;
    }
}
