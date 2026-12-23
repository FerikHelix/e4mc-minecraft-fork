package link.e4mc;

import java.util.concurrent.CompletableFuture;

/** Holds the session of the running server, and coordinates stopping and restarting it. */
public class SessionSlot<S extends SessionSlot.Session<S>> {
    public interface Session<S> {
        void startAsync();

        CompletableFuture<Void> stop();

        boolean isStopping();

        /** Creates an unstarted session that serves the same server. */
        S fresh();
    }

    private S current = null;
    private boolean restarting = false;

    public synchronized S get() {
        return current;
    }

    /** Replaces the current session, stopping it if there is one, and starts the new one. */
    public void start(S session) {
        S old;
        synchronized (this) {
            old = current;
            current = session;
            restarting = false;
        }
        if (old != null) {
            old.stop();
        }
        session.startAsync();
    }

    /** @return whether there was anything to stop */
    public boolean stop() {
        S session;
        synchronized (this) {
            session = current;
            if (session == null) {
                return false;
            }
            boolean cancelledRestart = restarting;
            restarting = false;
            if (session.isStopping()) {
                return cancelledRestart;
            }
        }
        session.stop();
        return true;
    }

    /** Stops the session and forgets it, for when the server itself goes away. */
    public void clear() {
        stop();
        synchronized (this) {
            current = null;
        }
    }

    /** @return whether there was a session to restart */
    public boolean restart() {
        S old;
        synchronized (this) {
            old = current;
            if (old == null) {
                return false;
            }
            restarting = true;
        }
        old.stop().whenComplete((ignored, t) -> {
            S next;
            synchronized (this) {
                // Stopped, replaced or already restarted in the meantime
                if (current != old || !restarting) {
                    return;
                }
                restarting = false;
                next = old.fresh();
                current = next;
            }
            next.startAsync();
        });
        return true;
    }
}
