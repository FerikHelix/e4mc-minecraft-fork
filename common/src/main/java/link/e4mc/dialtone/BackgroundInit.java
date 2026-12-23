package link.e4mc.dialtone;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

/** Creates a value once on a background thread when it's first needed. Failures aren't kept, so that they can be retried. */
class BackgroundInit<T> {
    private final Callable<T> creator;
    private final String threadName;
    private CompletableFuture<T> current = null;

    BackgroundInit(Callable<T> creator, String threadName) {
        this.creator = creator;
        this.threadName = threadName;
    }

    synchronized CompletableFuture<T> get() {
        if (current == null || current.isCompletedExceptionally()) {
            var future = new CompletableFuture<T>();
            current = future;
            var thread = new Thread(() -> {
                try {
                    future.complete(creator.call());
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            }, threadName);
            thread.setDaemon(true);
            thread.start();
        }
        return current;
    }
}
