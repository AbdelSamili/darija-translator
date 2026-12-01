package ma.darija.translator.security;

import jakarta.annotation.security.DeclareRoles;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.security.enterprise.authentication.mechanism.http.BasicAuthenticationMechanismDefinition;

/**
 * Active l'authentification HTTP Basic de Jakarta Security pour toute l'application.
 * Les identifiants sont validés par {@link TranslatorIdentityStore}.
 */
@BasicAuthenticationMechanismDefinition(realmName = SecurityConfig.REALM)
@DeclareRoles({UserRepository.TRANSLATOR_ROLE})
@ApplicationScoped
public class SecurityConfig {
    public static final String REALM = "darija-translator";
}
