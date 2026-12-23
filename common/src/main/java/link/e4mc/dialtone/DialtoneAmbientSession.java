package link.e4mc.dialtone;

import io.netty.channel.DefaultEventLoopGroup;
import io.netty.channel.EventLoopGroup;
import link.e4mc.E4mcClient;
import link.e4mc.QuiclimeSession;
import link.e4mc.iroh.Endpoint;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/** The endpoint shared by all outgoing Dialtone connections. Started on first use, and kept for as long as the game runs. */
public class DialtoneAmbientSession {
    public static final DialtoneAmbientSession INSTANCE = new DialtoneAmbientSession();
    static final byte[] ALPN = "e4mc-dialtone".getBytes(StandardCharsets.UTF_8);

    public EventLoopGroup group = new DefaultEventLoopGroup();
    private final BackgroundInit<Endpoint> endpoint = new BackgroundInit<>(() -> {
        E4mcClient.LOGGER.info("Starting DialtoneAmbientSession!");
        var created = createEndpoint();
        new DialtoneDispatcher(created, "Dialtone Session Dispatcher").start();
        return created;
    }, "Dialtone Session Init");

    private DialtoneAmbientSession() {}

    CompletableFuture<Endpoint> endpoint() {
        return endpoint.get();
    }

    /** Blocks on network requests, so don't call this on an event loop. */
    public static Endpoint createEndpoint() throws Exception {
        return new Endpoint(new byte[][]{ALPN}, QuiclimeSession.getRelayMap());
    }
}
