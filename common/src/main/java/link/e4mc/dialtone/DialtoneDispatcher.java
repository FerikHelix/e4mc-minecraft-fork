package link.e4mc.dialtone;

import link.e4mc.iroh.Endpoint;
import link.e4mc.iroh.NativeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Runs the callbacks of an endpoint on a thread of its own. It has to keep running until the endpoint has closed, as
 * the closing itself is also reported through a callback.
 */
class DialtoneDispatcher {
    private static final Logger LOGGER = LoggerFactory.getLogger("e4mc");

    private final Supplier<Runnable> source;
    private final Thread thread;
    private final AtomicBoolean shutdownStarted = new AtomicBoolean(false);
    private volatile boolean stopping = false;

    DialtoneDispatcher(Endpoint endpoint, String name) {
        this(endpoint::pollCallbackLoop, name);
    }

    DialtoneDispatcher(Supplier<Runnable> source, String name) {
        this.source = source;
        this.thread = new Thread(this::run, name);
        this.thread.setDaemon(true);
    }

    void start() {
        thread.start();
    }

    /**
     * Closes the endpoint without waiting for it, and ends this thread once that is done.
     *
     * @param close   starts closing the endpoint
     * @param release frees the endpoint, which also wakes up a poll that is still waiting
     */
    void shutdown(Supplier<CompletableFuture<Void>> close, Runnable release) {
        if (!shutdownStarted.compareAndSet(false, true)) {
            return;
        }
        CompletableFuture<Void> closing;
        try {
            closing = close.get();
        } catch (Throwable t) {
            closing = CompletableFuture.failedFuture(t);
        }
        closing.whenComplete((ignored, t) -> {
            stopping = true;
            release.run();
        });
    }

    boolean join(long millis) throws InterruptedException {
        thread.join(millis);
        return !thread.isAlive();
    }

    private void run() {
        while (!stopping) {
            try {
                source.get().run();
            } catch (NativeException e) {
                if (!stopping) {
                    LOGGER.error("poll exc, stopping", e);
                }
                return;
            } catch (Throwable e) {
                if (!stopping) {
                    LOGGER.error("poll exc, continuing", e);
                }
            }
        }
    }
}
