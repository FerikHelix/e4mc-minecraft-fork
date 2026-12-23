package link.e4mc;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class SessionSlotTest {
    private static class FakeSession implements SessionSlot.Session<FakeSession> {
        final List<FakeSession> all;
        final CompletableFuture<Void> stopped = new CompletableFuture<>();
        boolean started = false;
        boolean stopping = false;

        FakeSession(List<FakeSession> all) {
            this.all = all;
            all.add(this);
        }

        @Override
        public void startAsync() {
            started = true;
        }

        @Override
        public CompletableFuture<Void> stop() {
            stopping = true;
            return stopped;
        }

        @Override
        public boolean isStopping() {
            return stopping;
        }

        @Override
        public FakeSession fresh() {
            return new FakeSession(all);
        }
    }

    private final List<FakeSession> all = new ArrayList<>();
    private final SessionSlot<FakeSession> slot = new SessionSlot<>();

    private FakeSession start() {
        var session = new FakeSession(all);
        slot.start(session);
        assertTrue(session.started);
        return session;
    }

    @Test
    void nothingToStopOrRestart() {
        assertFalse(slot.stop());
        assertFalse(slot.restart());
    }

    @Test
    void restartsAHealthySessionOnceItHasStopped() {
        var old = start();
        assertTrue(slot.restart());
        assertTrue(old.stopping);
        assertSame(old, slot.get());
        old.stopped.complete(null);
        assertNotSame(old, slot.get());
        assertTrue(slot.get().started);
    }

    @Test
    void restartsAStoppedSession() {
        var old = start();
        assertTrue(slot.stop());
        old.stopped.complete(null);
        assertFalse(slot.stop());
        assertTrue(slot.restart());
        assertNotSame(old, slot.get());
        assertTrue(slot.get().started);
    }

    @Test
    void repeatedRestartsStartOneSession() {
        var old = start();
        slot.restart();
        slot.restart();
        old.stopped.complete(null);
        assertEquals(2, all.size());
    }

    @Test
    void stoppingCancelsAPendingRestart() {
        var old = start();
        slot.restart();
        assertTrue(slot.stop());
        old.stopped.complete(null);
        assertEquals(1, all.size());
    }

    @Test
    void closingTheServerCancelsAPendingRestart() {
        var old = start();
        slot.restart();
        slot.clear();
        old.stopped.complete(null);
        assertEquals(1, all.size());
        assertNull(slot.get());
        assertFalse(slot.restart());
    }
}
