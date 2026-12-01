package ma.darija.translator.security;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Hachage des mots de passe avec PBKDF2 (JDK uniquement).
 * Format : {@code PBKDF2WithHmacSHA512:<itérations>:<sel base64>:<hash base64>}.
 *
 * <p>Générer un hash (cmd, depuis backend\ après {@code mvn compile}) :
 * {@code java -cp target\classes ma.darija.translator.security.PasswordHasher monMotDePasse}
 */
public final class PasswordHasher {

    static final String ALGORITHM = "PBKDF2WithHmacSHA512";
    static final int DEFAULT_ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 512;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {
    }

    public static String hash(char[] password) {
        return hash(password, DEFAULT_ITERATIONS);
    }

    static String hash(char[] password, int iterations) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] key = derive(ALGORITHM, password, salt, iterations, KEY_BITS);
        Base64.Encoder b64 = Base64.getEncoder();
        return ALGORITHM + ":" + iterations + ":" + b64.encodeToString(salt) + ":" + b64.encodeToString(key);
    }

    /** Vérifie un mot de passe ; renvoie {@code false} (sans exception) si le hash est mal formé. */
    public static boolean verify(char[] password, String storedHash) {
        if (password == null || storedHash == null) {
            return false;
        }
        String[] parts = storedHash.trim().split(":");
        if (parts.length != 4 || !parts[0].startsWith("PBKDF2WithHmac")) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            if (iterations < 1 || salt.length == 0 || expected.length == 0) {
                return false;
            }
            byte[] actual = derive(parts[0], password, salt, iterations, expected.length * 8);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return false;
        }
    }

    private static byte[] derive(String algorithm, char[] password, byte[] salt, int iterations, int bits) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, bits);
        try {
            return SecretKeyFactory.getInstance(algorithm).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Algorithme indisponible : " + algorithm, e);
        } finally {
            spec.clearPassword();
        }
    }

    /** Outil en ligne de commande : affiche le hash du mot de passe passé en argument. */
    public static void main(String[] args) {
        char[] password;
        if (args.length == 1) {
            password = args[0].toCharArray();
        } else if (System.console() != null) {
            password = System.console().readPassword("Mot de passe : ");
        } else {
            System.err.println("Usage : java -cp target\\classes ma.darija.translator.security.PasswordHasher <motDePasse>");
            System.exit(1);
            return;
        }
        System.out.println(hash(password));
        Arrays.fill(password, '\0');
    }
}
