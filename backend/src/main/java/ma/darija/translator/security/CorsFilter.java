package ma.darija.translator.security;

import jakarta.inject.Inject;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ma.darija.translator.config.TranslatorConfig;

import java.io.IOException;

/**
 * Filtre CORS. Il s'exécute aussi sur le dispatch ERROR : les réponses 401/403 générées par
 * la sécurité du conteneur reçoivent donc les en-têtes CORS (lisibles par le navigateur).
 * Les requêtes OPTIONS de pré-vérification sont traitées ici, sans authentification.
 */
@WebFilter(urlPatterns = "/*", dispatcherTypes = {DispatcherType.REQUEST, DispatcherType.ERROR})
public class CorsFilter extends HttpFilter {

    @Inject
    TranslatorConfig config;

    private CorsPolicy policy;

    @Override
    public void init() {
        policy = new CorsPolicy(config.corsAllowedOrigins());
    }

    @Override
    protected void doFilter(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        String origin = req.getHeader("Origin");
        boolean allowed = policy.isAllowed(origin);
        boolean preflight = "OPTIONS".equalsIgnoreCase(req.getMethod())
                && req.getHeader("Access-Control-Request-Method") != null
                && req.getDispatcherType() == DispatcherType.REQUEST;

        if (origin != null) {
            res.addHeader("Vary", "Origin");
        }
        if (allowed) {
            res.setHeader("Access-Control-Allow-Origin", origin);
            res.setHeader("Access-Control-Allow-Credentials", "true");
            res.setHeader("Access-Control-Expose-Headers", CorsPolicy.EXPOSED_HEADERS);
        }

        if (preflight) {
            if (!allowed) {
                res.setStatus(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
            res.setHeader("Access-Control-Allow-Methods", CorsPolicy.ALLOWED_METHODS);
            res.setHeader("Access-Control-Allow-Headers", CorsPolicy.ALLOWED_HEADERS);
            res.setHeader("Access-Control-Max-Age", CorsPolicy.MAX_AGE_SECONDS);
            res.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        chain.doFilter(req, res);
    }
}
