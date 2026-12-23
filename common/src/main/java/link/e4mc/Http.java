package link.e4mc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Blocking HTTP requests that never take longer than a fixed limit. Don't use these on event loops. */
public class Http {
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final Duration LIMIT = Duration.ofSeconds(10);

    private Http() {}

    /** @param headers alternating names and values */
    public static HttpResponse<String> get(URI uri, String... headers) throws Exception {
        return get(LIMIT, uri, headers);
    }

    static HttpResponse<String> get(Duration limit, URI uri, String... headers) throws Exception {
        var builder = HttpRequest.newBuilder(uri);
        if (headers.length > 0) {
            builder.headers(headers);
        }
        // The timeout of the request itself doesn't cover receiving the body, so limit the whole exchange instead
        var exchange = CLIENT.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString());
        try {
            return exchange.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new HttpTimeoutException("No complete response from " + uri + " within " + limit.toMillis() + "ms");
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        } finally {
            exchange.cancel(true);
        }
    }
}
