package ma.darija.translator.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    @Test
    void unHashSeVerifieAvecLeBonMotDePasse() {
        String hash = PasswordHasher.hash("s3cret!".toCharArray(), 1000);
        assertTrue(hash.startsWith("PBKDF2WithHmacSHA512:1000:"));
        assertTrue(PasswordHasher.verify("s3cret!".toCharArray(), hash));
    }

    @Test
    void mauvaisMotDePasseRefuse() {
        String hash = PasswordHasher.hash("s3cret!".toCharArray(), 1000);
        assertFalse(PasswordHasher.verify("S3cret!".toCharArray(), hash));
        assertFalse(PasswordHasher.verify("".toCharArray(), hash));
    }

    @Test
    void leSelRendChaqueHashUnique() {
        assertNotEquals(PasswordHasher.hash("abc".toCharArray(), 1000), PasswordHasher.hash("abc".toCharArray(), 1000));
    }

    @Test
    void leHashParDefautUtiliseLesIterationsRecommandees() {
        String hash = PasswordHasher.hash("abc".toCharArray());
        assertTrue(hash.startsWith("PBKDF2WithHmacSHA512:" + PasswordHasher.DEFAULT_ITERATIONS + ":"));
        assertTrue(PasswordHasher.verify("abc".toCharArray(), hash));
    }

    @Test
    void unHashMalFormeEstRefuseSansException() {
        for (String bad : new String[]{null, "", "texte-en-clair", "PBKDF2WithHmacSHA512:abc:xx:yy",
                "PBKDF2WithHmacSHA512:1000:!!!:???", "MD5:1:AAAA:AAAA", "PBKDF2WithHmacFOO:1000:AAAA:AAAA"}) {
            assertFalse(PasswordHasher.verify("abc".toCharArray(), bad), "hash : " + bad);
        }
        assertFalse(PasswordHasher.verify(null, PasswordHasher.hash("abc".toCharArray(), 1000)));
    }
}
