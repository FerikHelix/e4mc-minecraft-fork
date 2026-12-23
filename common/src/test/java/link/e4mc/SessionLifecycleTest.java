package link.e4mc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class SessionLifecycleTest {
    private final SessionLifecycle lifecycle = new SessionLifecycle();
    private final List<Integer> closed = new ArrayList<>();

    private boolean open(int id) {
        return lifecycle.adopt(() -> {
            closed.add(id);
            return CompletableFuture.completedFuture(null);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void stoppingAtAnyStepClosesEverything(int stepsBeforeStop) {
        for (int i = 0; i < stepsBeforeStop; i++) {
            assertTrue(open(i));
        }
        assertTrue(lifecycle.stop().isDone());
        for (int i = stepsBeforeStop; i < 3; i++) {
            assertFalse(open(i));
        }
        assertEquals(3, closed.size());
        assertFalse(lifecycle.markStarted());
        assertEquals(SessionLifecycle.State.STOPPED, lifecycle.state());
    }

    @Test
    void closesNewestFirstAndWaitsForEach() {
        var pending = new CompletableFuture<Void>();
        open(1);
        lifecycle.adopt(() -> pending);
        var stopped = lifecycle.stop();
        assertEquals(SessionLifecycle.State.STOPPING, lifecycle.state());
        assertTrue(closed.isEmpty());
        pending.complete(null);
        assertEquals(List.of(1), closed);
        assertTrue(stopped.isDone());
    }

    @Test
    void repeatedStopsCloseOnce() {
        open(1);
        assertSame(lifecycle.stop(), lifecycle.stop());
        assertEquals(List.of(1), closed);
    }

    @Test
    void failingToCloseDoesNotKeepOthersOpen() {
        open(1);
        lifecycle.adopt(() -> CompletableFuture.failedFuture(new RuntimeException()));
        lifecycle.adopt(() -> {
            throw new RuntimeException();
        });
        assertTrue(lifecycle.stop().isDone());
        assertEquals(List.of(1), closed);
    }

    @Test
    void onlyReportsTheFirstFailure() {
        var first = new RuntimeException("first");
        assertTrue(lifecycle.markUnhealthy(first));
        assertFalse(lifecycle.markUnhealthy(new RuntimeException("second")));
        assertSame(first, lifecycle.failureCause());
        lifecycle.stop();
        assertEquals(SessionLifecycle.State.STOPPED, lifecycle.state());
    }

    @Test
    void stoppingIsNotAFailure() {
        lifecycle.markStarted();
        lifecycle.stop();
        assertFalse(lifecycle.markUnhealthy(new RuntimeException()));
        assertNull(lifecycle.failureCause());
    }
}
