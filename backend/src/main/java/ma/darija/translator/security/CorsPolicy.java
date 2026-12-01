package ma.darija.translator.security;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Règles CORS : liste de motifs d'origine ({@code *} = n'importe quelle suite de caractères),
 * ex. {@code chrome-extension://*}, {@code http://localhost:*}.
 */
public class CorsPolicy {

    public static final String ALLOWED_METHODS = "GET, POST, OPTIONS";
    public static final String ALLOWED_HEADERS = "Authorization, Content-Type, Accept";
    public static final String EXPOSED_HEADERS = "WWW-Authenticate";
    public static final String MAX_AGE_SECONDS = "3600";

    private final List<Pattern> patterns;

    public CorsPolicy(String allowedOrigins) {
        this.patterns = Arrays.stream(allowedOrigins == null ? new String[0] : allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(CorsPolicy::toPattern)
                .collect(Collectors.toUnmodifiableList());
    }

    private static Pattern toPattern(String glob) {
        StringBuilder regex = new StringBuilder();
        for (String piece : glob.split("\\*", -1)) {
            if (!regex.isEmpty()) {
                regex.append("[^/\\s]*");
            }
            regex.append(Pattern.quote(piece));
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
    }

    public boolean isAllowed(String origin) {
        if (origin == null || origin.isBlank() || origin.equals("null")) {
            return false;
        }
        return patterns.stream().anyMatch(p -> p.matcher(origin).matches());
    }
}
