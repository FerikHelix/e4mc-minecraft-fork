package link.e4mc;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuiclimeSessionTest {
    private final List<String> notifications = new ArrayList<>();
    private final QuiclimeSession session = new QuiclimeSession(null, null, new HostNotifier() {
        @Override
        public void domainAssigned(String domain) {
            notifications.add("domain " + domain);
        }

        @Override
        public void broadcast(String message) {
            notifications.add("broadcast " + message);
        }

        @Override
        public void relayLost() {
            notifications.add("relay lost");
        }

        @Override
        public void error() {
            notifications.add("error");
        }
    });

    private void assignDomain() {
        session.handleControlMessage(null, new ControlMessageCodec.DomainAssignmentCompleteMessageClientbound("a.e4mc.link"));
    }

    @Test
    void announcesTheDomain() {
        assignDomain();
        assertEquals(List.of("domain a.e4mc.link"), notifications);
        assertEquals(SessionLifecycle.State.STARTED, session.state());
    }

    @Test
    void announcesNothingAfterBeingStopped() {
        session.stop();
        assignDomain();
        assertTrue(notifications.isEmpty());
        assertEquals(SessionLifecycle.State.STOPPED, session.state());
    }

    @Test
    void reportsUnexpectedRelayLossOnce() {
        assignDomain();
        session.onRelayInactive();
        session.onRelayInactive();
        assertEquals(List.of("domain a.e4mc.link", "relay lost"), notifications);
        assertEquals(SessionLifecycle.State.UNHEALTHY, session.state());
        session.stop();
        assertEquals(SessionLifecycle.State.STOPPED, session.state());
    }

    @Test
    void doesNotReportRequestedStopsAsRelayLoss() {
        assignDomain();
        session.stop();
        session.onRelayInactive();
        assertEquals(List.of("domain a.e4mc.link"), notifications);
        assertEquals(SessionLifecycle.State.STOPPED, session.state());
    }

    @Test
    void survivesDialtoneFailure() {
        assignDomain();
        session.onDialtoneFailed(new RuntimeException("expected in this test"));
        assertEquals(SessionLifecycle.State.STARTED, session.state());
        assertEquals(List.of("domain a.e4mc.link"), notifications);
    }
}
