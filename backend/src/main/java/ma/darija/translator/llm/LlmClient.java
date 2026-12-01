package ma.darija.translator.llm;

/** Abstraction d'un modèle de langage (Gemini, mock, LLM local plus tard). */
public interface LlmClient {

    /**
     * Envoie une consigne système et un message utilisateur, renvoie le texte généré.
     *
     * @throws ma.darija.translator.error.LlmNotConfiguredException clé absente
     * @throws ma.darija.translator.error.LlmQuotaExceededException quota dépassé
     * @throws ma.darija.translator.error.LlmException toute autre erreur du LLM
     */
    String generate(String systemInstruction, String userPrompt);

    /** Nom du fournisseur ("gemini", "mock"…). */
    String providerName();

    /** Nom du modèle utilisé. */
    String modelName();

    /** {@code true} si le client dispose de sa configuration (clé API…). */
    boolean isConfigured();
}
