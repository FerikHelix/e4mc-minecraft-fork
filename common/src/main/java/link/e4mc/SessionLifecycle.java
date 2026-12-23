package link.e4mc;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;

/**
 * Tracks the state of a session and everything it has opened, so that stopping it always closes all of it,
 * including resources that only finish opening after the stop was requested.
 */
class SessionLifecycle {
    enum State {
        STARTING,
        STARTED,
        UNHEALTHY,
        STOPPING,
        STOPPED
    }

    interface Resource {
        CompletableFuture<?> close();
    }

    private final Deque<Resource> resources = new ArrayDeque<>();
    private final CompletableFuture<Void> stopped = new CompletableFuture<>();
    private State state = State.STARTING;
    private Throwable failureCause = null;

    synchronized State state() {
        return state;
    }

    synchronized Throwable failureCause() {
        return failureCause;
    }

    synchronized boolean isStopping() {
        return state == State.STOPPING || state == State.STOPPED;
    }

    /**
     * Hands over a newly opened resource. If the session is already stopping it is closed right away.
     *
     * @return whether startup may continue
     */
    boolean adopt(Resource resource) {
        synchronized (this) {
            if (!isStopping()) {
                resources.push(resource);
                return true;
            }
        }
        resource.close();
        return false;
    }

    /** @return whether the session just became started; never true once it has failed or been stopped */
    synchronized boolean markStarted() {
        if (state != State.STARTING) {
            return false;
        }
        state = State.STARTED;
        return true;
    }

    /** @return whether the session just became unhealthy; false if it already was, or if it is stopping */
    synchronized boolean markUnhealthy(Throwable cause) {
        if (state != State.STARTING && state != State.STARTED) {
            return false;
        }
        state = State.UNHEALTHY;
        failureCause = cause;
        return true;
    }

    /** Closes everything, most recently opened first. Safe to call repeatedly. */
    CompletableFuture<Void> stop() {
        synchronized (this) {
            if (isStopping()) {
                return stopped;
            }
            state = State.STOPPING;
        }
        closeNext();
        return stopped;
    }

    private void closeNext() {
        Resource next;
        synchronized (this) {
            next = resources.poll();
            if (next == null) {
                state = State.STOPPED;
            }
        }
        if (next == null) {
            stopped.complete(null);
            return;
        }
        CompletableFuture<?> closing;
        try {
            closing = next.close();
        } catch (Throwable t) {
            closing = CompletableFuture.failedFuture(t);
        }
        // One resource failing to close must not keep the others open
        closing.whenComplete((ignored, t) -> closeNext());
    }
}
