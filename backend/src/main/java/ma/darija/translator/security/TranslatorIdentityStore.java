package ma.darija.translator.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.security.enterprise.credential.UsernamePasswordCredential;
import jakarta.security.enterprise.identitystore.CredentialValidationResult;
import jakarta.security.enterprise.identitystore.IdentityStore;

import java.util.Optional;

/**
 * IdentityStore personnalisée : vérifie le couple utilisateur / mot de passe reçu par le
 * mécanisme Basic contre les hash PBKDF2 de {@link UserRepository} et renvoie les groupes
 * (= rôles) de l'utilisateur.
 */
@ApplicationScoped
public class TranslatorIdentityStore implements IdentityStore {

    /** Hash factice : un utilisateur inconnu coûte autant qu'un mauvais mot de passe (pas de fuite par le temps de réponse). */
    private static final String DUMMY_HASH = PasswordHasher.hash("dummy-password".toCharArray());

    private UserRepository users;

    /** Requis par CDI (proxy). */
    protected TranslatorIdentityStore() {
    }

    @Inject
    public TranslatorIdentityStore(UserRepository users) {
        this.users = users;
    }

    public CredentialValidationResult validate(UsernamePasswordCredential credential) {
        Optional<UserRepository.User> user = users.find(credential.getCaller());
        String hash = user.map(UserRepository.User::passwordHash).orElse(DUMMY_HASH);
        boolean passwordOk = PasswordHasher.verify(credential.getPassword().getValue(), hash);
        if (user.isEmpty() || !passwordOk) {
            return CredentialValidationResult.INVALID_RESULT;
        }
        return new CredentialValidationResult(user.get().name(), user.get().roles());
    }
}
