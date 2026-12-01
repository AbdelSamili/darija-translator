package ma.darija.translator.rest;

import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ma.darija.translator.rest.dto.ErrorResponse;

import java.io.IOException;

/**
 * Page d'erreur (déclarée dans web.xml) : renvoie les 401/403 de la sécurité du conteneur
 * au même format JSON que les autres erreurs. L'en-tête WWW-Authenticate est conservé.
 */
@WebServlet("/errors/*")
public class ErrorPageServlet extends HttpServlet {

    private static final Jsonb JSONB = JsonbBuilder.create();

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Object code = req.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = code instanceof Integer i ? i : res.getStatus();
        ErrorResponse body = switch (status) {
            case 401 -> new ErrorResponse(401, "UNAUTHORIZED",
                    "Authentification requise : identifiants Basic manquants ou incorrects.");
            case 403 -> new ErrorResponse(403, "FORBIDDEN",
                    "Accès refusé : le rôle \"translator\" est nécessaire.");
            default -> new ErrorResponse(status, "HTTP_" + status, "Erreur HTTP " + status + ".");
        };
        res.setStatus(status);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write(JSONB.toJson(body));
    }
}
