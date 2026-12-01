package ma.darija.translator.security;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests d'intégration de la sécurité, contre le serveur lancé (mvn liberty:dev).
 * Identifiants passés en propriétés système (jamais dans le code) :
 * <pre>
 * mvn test-compile failsafe:integration-test failsafe:verify ^
 *   -Dit.user=alice -Dit.password=... -Dit.noRoleUser=bob -Dit.noRolePassword=...
 * </pre>
 * Les tests sont ignorés si le serveur ou les identifiants sont absents.
 */
class SecurityIT {

    private static final String BASE = System.getProperty("it.baseUrl", "http://localhost:9080");
    private static final String TRANSLATE = BASE + "/api/translate";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeAll
    static void serveurDisponible() {
        try {
            HTTP.send(HttpRequest.newBuilder(URI.create(BASE + "/api/health")).build(),
                    HttpResponse.BodyHandlers.discarding());
        } catch (IOException | InterruptedException e) {
            Assumptions.abort("Serveur indisponible sur " + BASE + " : lancez mvn liberty:dev");
        }
    }

    private static String prop(String name) {
        String v = System.getProperty(name);
        Assumptions.assumeTrue(v != null && !v.isBlank(), "Propriété -D" + name + " non définie");
        return v;
    }

    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> translate(String authorization, String json) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(TRANSLATE))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (authorization != null) {
            b.header("Authorization", authorization);
        }
        return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static final String HELLO = "{\"text\":\"Good morning\",\"sourceLanguage\":\"en\"}";

    @Test
    void sansIdentifiants401AvecWwwAuthenticate() throws Exception {
        HttpResponse<String> r = translate(null, HELLO);
        assertEquals(401, r.statusCode());
        String challenge = r.headers().firstValue("WWW-Authenticate").orElse("");
        assertTrue(challenge.startsWith("Basic"), "WWW-Authenticate : " + challenge);
        assertTrue(r.body().contains("UNAUTHORIZED"), r.body());
    }

    @Test
    void mauvaisIdentifiants401() throws Exception {
        HttpResponse<String> r = translate(basic(prop("it.user"), "mauvais-mot-de-passe"), HELLO);
        assertEquals(401, r.statusCode());
        assertTrue(r.headers().firstValue("WWW-Authenticate").isPresent());
    }

    @Test
    void utilisateurInconnu401() throws Exception {
        assertEquals(401, translate(basic("inconnu-xyz", "x"), HELLO).statusCode());
    }

    @Test
    void utilisateurSansRole403() throws Exception {
        HttpResponse<String> r = translate(basic(prop("it.noRoleUser"), prop("it.noRolePassword")), HELLO);
        assertEquals(403, r.statusCode());
        assertTrue(r.body().contains("FORBIDDEN"), r.body());
    }

    @Test
    void bonsIdentifiants200() throws Exception {
        HttpResponse<String> r = translate(basic(prop("it.user"), prop("it.password")), HELLO);
        // L'authentification a réussi même si Gemini est surchargé : on annule plutôt que d'échouer.
        Assumptions.assumeFalse(r.statusCode() == 502 || r.statusCode() == 429,
                "Gemini indisponible (" + r.statusCode() + ") : " + r.body());
        assertEquals(200, r.statusCode(), r.body());
        assertTrue(r.body().contains("\"translation\""), r.body());
    }

    @Test
    void bonsIdentifiantsEtTexteVide400SansAppelGemini() throws Exception {
        HttpResponse<String> r = translate(basic(prop("it.user"), prop("it.password")), "{\"text\":\"\"}");
        assertEquals(400, r.statusCode());
    }

    @Test
    void healthResteePublic() throws Exception {
        HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(BASE + "/api/health")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"UP\""));
    }

    private static HttpResponse<String> preflight(String origin) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(TRANSLATE))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void preflightCorsDepuisLExtensionChrome() throws Exception {
        HttpResponse<String> r = preflight("chrome-extension://abcdefghijklmnop");
        assertEquals(204, r.statusCode());
        assertEquals("chrome-extension://abcdefghijklmnop",
                r.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
        assertTrue(r.headers().firstValue("Access-Control-Allow-Headers").orElse("").contains("Authorization"));
        assertTrue(r.headers().firstValue("Access-Control-Allow-Methods").orElse("").contains("POST"));
    }

    @Test
    void preflightCorsOrigineRefusee() throws Exception {
        HttpResponse<String> r = preflight("https://evil.example.com");
        assertEquals(403, r.statusCode());
        assertFalse(r.headers().firstValue("Access-Control-Allow-Origin").isPresent());
    }

    @Test
    void uneReponse401PorteAussiLesEnTetesCors() throws Exception {
        HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(TRANSLATE))
                .header("Origin", "http://localhost:8081")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(HELLO)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, r.statusCode());
        assertEquals("http://localhost:8081", r.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
    }
}
