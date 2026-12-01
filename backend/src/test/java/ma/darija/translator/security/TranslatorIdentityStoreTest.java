package ma.darija.translator.security;

import jakarta.security.enterprise.credential.UsernamePasswordCredential;
import jakarta.security.enterprise.identitystore.CredentialValidationResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Properties;
import java.util.Set;

import static jakarta.security.enterprise.identitystore.CredentialValidationResult.Status.INVALID;
import static jakarta.security.enterprise.identitystore.CredentialValidationResult.Status.VALID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslatorIdentityStoreTest {

    // Mots de passe de test uniquement (seuls leurs hash sont donnés au store).
    private static String mainHash;
    private static String aliceHash;
    private static String bobHash;

    @BeforeAll
    static void hashes() {
        mainHash = PasswordHasher.hash("main-pass".toCharArray(), 1000);
        aliceHash = PasswordHasher.hash("alice-pass".toCharArray(), 1000);
        bobHash = PasswordHasher.hash("bob-pass".toCharArray(), 1000);
    }

    private static TranslatorIdentityStore store() {
        Properties file = new Properties();
        file.setProperty("alice.password", aliceHash);
        file.setProperty("alice.roles", "translator, admin");
        file.setProperty("bob.password", bobHash);
        file.setProperty("bob.roles", "");
        file.setProperty("charlie.roles", "translator"); // pas de mot de passe → ignoré
        file.setProperty("dave.password", "   ");          // hash vide → ignoré
        return new TranslatorIdentityStore(new UserRepository("main", mainHash, file));
    }

    private static CredentialValidationResult login(String user, String password) {
        return store().validate(new UsernamePasswordCredential(user, password));
    }

    @Test
    void utilisateurPrincipalDepuisLEnvironnementAvecLeRoleTranslator() {
        CredentialValidationResult r = login("main", "main-pass");
        assertEquals(VALID, r.getStatus());
        assertEquals("main", r.getCallerPrincipal().getName());
        assertEquals(Set.of("translator"), r.getCallerGroups());
    }

    @Test
    void utilisateurDuFichierAvecSesRoles() {
        CredentialValidationResult r = login("alice", "alice-pass");
        assertEquals(VALID, r.getStatus());
        assertEquals(Set.of("translator", "admin"), r.getCallerGroups());
    }

    @Test
    void utilisateurSansRoleEstAuthentifieMaisSansGroupe() {
        CredentialValidationResult r = login("bob", "bob-pass");
        assertEquals(VALID, r.getStatus());
        assertTrue(r.getCallerGroups().isEmpty());
    }

    @Test
    void mauvaisMotDePasseRefuse() {
        assertEquals(INVALID, login("alice", "wrong").getStatus());
        assertEquals(INVALID, login("main", "alice-pass").getStatus());
    }

    @Test
    void utilisateurInconnuRefuse() {
        assertEquals(INVALID, login("eve", "alice-pass").getStatus());
    }

    @Test
    void entreesMalFormeesIgnorees() {
        UserRepository repo = new UserRepository(null, null, new Properties() {{
            setProperty("charlie.roles", "translator");
            setProperty("dave.password", " ");
        }});
        assertEquals(0, repo.size());
        assertEquals(INVALID, login("charlie", "").getStatus());
    }

    @Test
    void utilisateurPrincipalSansHashIgnore() {
        assertEquals(0, new UserRepository("main", null, null).size());
    }
}
