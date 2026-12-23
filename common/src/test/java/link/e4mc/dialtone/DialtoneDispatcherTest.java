package link.e4mc.dialtone;

import link.e4mc.iroh.NativeException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DialtoneDispatcherTest {
    private final LinkedBlockingQueue<Runnable> callbacks = new LinkedBlockingQueue<>();
    private final AtomicInteger polls = new AtomicInteger();
    private final DialtoneDispatcher dispatcher = new DialtoneDispatcher(() -> {
        polls.incrementAndGet();
        try {
            return callbacks.take();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }, "test dispatcher");

    private final AtomicInteger releases = new AtomicInteger();

    @Test
    void releasesTheEndpointOnceItReportsBeingClosed() throws Exception {
        dispatcher.start();
        var closed = new CompletableFuture<Void>();
        dispatcher.shutdown(() -> closed, releases::incrementAndGet);
        dispatcher.shutdown(() -> closed, releases::incrementAndGet);
        assertEquals(0, releases.get());
        callbacks.add(() -> closed.complete(null));
        assertTrue(dispatcher.join(5000));
        assertEquals(1, releases.get());
        assertEquals(1, polls.get());
    }

    @Test
    void releasesTheEndpointWhenClosingItFails() throws Exception {
        dispatcher.start();
        dispatcher.shutdown(() -> {
            throw new NativeException("expected in this test");
        }, () -> {
            releases.incrementAndGet();
            // Freeing the endpoint is what ends a waiting poll
            callbacks.add(() -> {
                throw new NativeException("shutting down");
            });
        });
        assertTrue(dispatcher.join(5000));
        assertEquals(1, releases.get());
    }

    @Test
    void keepsGoingAfterACallbackFails() throws Exception {
        dispatcher.start();
        callbacks.add(() -> {
            throw new IllegalStateException("expected in this test");
        });
        callbacks.add(() -> dispatcher.shutdown(() -> CompletableFuture.completedFuture(null), releases::incrementAndGet));
        assertTrue(dispatcher.join(5000));
        assertEquals(2, polls.get());
    }
}
