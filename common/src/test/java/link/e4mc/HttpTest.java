package link.e4mc;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class HttpTest {
    private final CountDownLatch finish = new CountDownLatch(1);
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private HttpServer server;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(executor);
        server.createContext("/ok", exchange -> {
            var body = exchange.getRequestHeaders().getFirst("Accept").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/silent", exchange -> waitForFinish());
        server.createContext("/stalling", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write(new byte[10]);
            exchange.getResponseBody().flush();
            waitForFinish();
        });
        server.start();
    }

    private void waitForFinish() {
        try {
            finish.await();
        } catch (InterruptedException ignored) {
        }
    }

    @AfterEach
    void stop() {
        finish.countDown();
        server.stop(0);
        executor.shutdownNow();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    @Test
    void returnsResponses() throws Exception {
        var response = Http.get(uri("/ok"), "Accept", "application/json");
        assertEquals(200, response.statusCode());
        assertEquals("application/json", response.body());
    }

    @Test
    void givesUpOnSilentServers() {
        assertThrows(HttpTimeoutException.class, () -> Http.get(Duration.ofMillis(300), uri("/silent")));
    }

    @Test
    void givesUpOnStallingBodies() {
        assertThrows(HttpTimeoutException.class, () -> Http.get(Duration.ofMillis(300), uri("/stalling")));
    }
}
