package ma.darija.translator.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CorsPolicyTest {

    private final CorsPolicy policy =
            new CorsPolicy("chrome-extension://*, http://localhost:*, http://127.0.0.1:*, https://app.example.ma");

    @Test
    void accepteExtensionChromeEtClientsLocaux() {
        assertTrue(policy.isAllowed("chrome-extension://abcdefghijklmnopabcdefghijklmnop"));
        assertTrue(policy.isAllowed("http://localhost:8081"));
        assertTrue(policy.isAllowed("http://127.0.0.1:8000"));
        assertTrue(policy.isAllowed("https://app.example.ma"));
    }

    @Test
    void refuseLesAutresOrigines() {
        assertFalse(policy.isAllowed("https://evil.com"));
        assertFalse(policy.isAllowed("http://localhost.evil.com"));
        assertFalse(policy.isAllowed("http://localhost:80/evil"));
        assertFalse(policy.isAllowed("https://app.example.ma.evil.com"));
        assertFalse(policy.isAllowed("moz-extension://abc"));
        assertFalse(policy.isAllowed("null"));
        assertFalse(policy.isAllowed(null));
        assertFalse(policy.isAllowed(""));
    }

    @Test
    void listeVideRefuseTout() {
        assertFalse(new CorsPolicy("").isAllowed("http://localhost:8081"));
        assertFalse(new CorsPolicy(null).isAllowed("http://localhost:8081"));
    }
}
