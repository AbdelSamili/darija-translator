package ma.darija.translator.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import ma.darija.translator.config.TranslatorConfig;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Utilisateurs autorisés, lus depuis la configuration (jamais depuis le code) :
 * <ol>
 *   <li>{@code TRANSLATOR_USER} + {@code TRANSLATOR_PASSWORD_HASH} : utilisateur principal, rôle {@code translator} ;</li>
 *   <li>{@code TRANSLATOR_USERS_FILE} (facultatif) : fichier properties
 *       {@code <nom>.password=<hash>} et {@code <nom>.roles=role1,role2}.</li>
 * </ol>
 * Les mots de passe sont stockés uniquement sous forme de hash PBKDF2 (voir {@link PasswordHasher}).
 */
@ApplicationScoped
public class UserRepository {

    public static final String TRANSLATOR_ROLE = "translator";
    private static final Logger LOG = Logger.getLogger(UserRepository.class.getName());

    /** Utilisateur configuré. */
    public record User(String name, String passwordHash, Set<String> roles) {
    }

    private Map<String, User> users;

    /** Requis par CDI (proxy). */
    protected UserRepository() {
    }

    @Inject
    public UserRepository(TranslatorConfig config) {
        this(config.translatorUser(), config.translatorPasswordHash(), loadFile(config.usersFile()));
    }

    /** Constructeur pour les tests. */
    public UserRepository(String mainUser, String mainPasswordHash, Properties fileUsers) {
        Map<String, User> map = new LinkedHashMap<>();
        if (fileUsers != null) {
            for (String key : fileUsers.stringPropertyNames()) {
                if (!key.endsWith(".password")) {
                    continue;
                }
                String name = key.substring(0, key.length() - ".password".length()).trim();
                String hash = fileUsers.getProperty(key, "").trim();
                if (name.isEmpty() || hash.isEmpty()) {
                    LOG.warning("Entrée d'utilisateur ignorée (nom ou hash vide) : " + key);
                    continue;
                }
                map.put(name, new User(name, hash, parseRoles(fileUsers.getProperty(name + ".roles", ""))));
            }
        }
        if (mainUser != null && mainPasswordHash != null) {
            map.put(mainUser, new User(mainUser, mainPasswordHash, Set.of(TRANSLATOR_ROLE)));
        } else if (mainUser != null) {
            LOG.warning("TRANSLATOR_USER est défini mais TRANSLATOR_PASSWORD_HASH est absent : utilisateur ignoré.");
        }
        this.users = Map.copyOf(map);
        if (users.isEmpty()) {
            LOG.warning("Aucun utilisateur configuré : toutes les traductions seront refusées (401). "
                    + "Définissez TRANSLATOR_USER et TRANSLATOR_PASSWORD_HASH.");
        } else {
            LOG.info(users.size() + " utilisateur(s) configuré(s).");
        }
    }

    public Optional<User> find(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(users.get(name));
    }

    public int size() {
        return users.size();
    }

    private static Set<String> parseRoles(String value) {
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(r -> !r.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Properties loadFile(String path) {
        Properties props = new Properties();
        if (path == null) {
            return props;
        }
        try (Reader reader = Files.newBufferedReader(Path.of(path), StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException e) {
            LOG.log(Level.SEVERE, "Impossible de lire le fichier d'utilisateurs TRANSLATOR_USERS_FILE : " + path, e);
        }
        return props;
    }
}
