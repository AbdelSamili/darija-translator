package ma.darija.translator.service;

import ma.darija.translator.llm.LlmClient;

/** Faux client LLM : renvoie une réponse prédéfinie ou lève une exception, sans réseau. */
class FakeLlmClient implements LlmClient {

    String response = "لاباس عليك؟";
    RuntimeException failure;
    String lastSystemInstruction;
    String lastUserPrompt;
    int calls;

    @Override
    public String generate(String systemInstruction, String userPrompt) {
        calls++;
        lastSystemInstruction = systemInstruction;
        lastUserPrompt = userPrompt;
        if (failure != null) {
            throw failure;
        }
        return response;
    }

    @Override
    public String providerName() {
        return "fake";
    }

    @Override
    public String modelName() {
        return "fake-model";
    }

    @Override
    public boolean isConfigured() {
        return true;
    }
}
