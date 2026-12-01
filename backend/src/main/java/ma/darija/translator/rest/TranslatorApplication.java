package ma.darija.translator.rest;

import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.core.Application;

/** Point d'entrée Jakarta REST : toutes les ressources sont sous /api. */
@ApplicationPath("/api")
public class TranslatorApplication extends Application {
}
