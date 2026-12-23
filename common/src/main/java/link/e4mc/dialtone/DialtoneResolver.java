package link.e4mc.dialtone;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Decides which resolvers may be asked for the Dialtone ticket of a host. */
public class DialtoneResolver {
    private static final Pattern HOST_NAME = Pattern.compile("[a-z0-9-]+(\\.[a-z0-9-]+)*");

    private DialtoneResolver() {}

    /** @return where to request the ticket, or empty if the resolver isn't the host itself or a parent domain of it */
    public static Optional<URI> ticketUri(String host, String resolver) {
        String target = normalize(host);
        String authority = normalize(resolver);
        if (!HOST_NAME.matcher(authority).matches()) {
            return Optional.empty();
        }
        if (!target.equals(authority) && !target.endsWith("." + authority)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new URI("https", authority, "/.well-known/dialtone_ticket/" + target, null));
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    private static String normalize(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.endsWith(".") ? lower.substring(0, lower.length() - 1) : lower;
    }
}
