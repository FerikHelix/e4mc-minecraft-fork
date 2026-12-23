package link.e4mc.dialtone;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class BackgroundInitTest {
    private final AtomicInteger attempts = new AtomicInteger();

    @Test
    void createsOnceForConcurrentUsersWithoutBlockingThem() {
        var release = new CountDownLatch(1);
        var init = new BackgroundInit<>(() -> {
            release.await();
            return attempts.incrementAndGet();
        }, "test init");
        var first = init.get();
        var second = init.get();
        assertFalse(first.isDone());
        release.countDown();
        assertEquals(1, first.join());
        assertEquals(1, second.join());
        assertEquals(1, init.get().join());
    }

    @Test
    void retriesAfterAFailure() {
        var init = new BackgroundInit<>(() -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("expected in this test");
            }
            return "ok";
        }, "test init");
        assertThrows(CompletionException.class, init.get()::join);
        assertEquals("ok", init.get().join());
    }
}
