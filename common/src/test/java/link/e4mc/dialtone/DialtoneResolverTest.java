package link.e4mc.dialtone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DialtoneResolverTest {
    @ParameterizedTest
    @CsvSource({
            "abc.e4mc.link, e4mc.link",
            "abc.e4mc.link, abc.e4mc.link",
            "ABC.e4mc.link, E4MC.LINK",
            "abc.e4mc.link., e4mc.link",
            "abc.e4mc.link, e4mc.link."
    })
    void acceptsTheHostAndItsParents(String host, String resolver) {
        assertTrue(DialtoneResolver.ticketUri(host, resolver).isPresent());
    }

    @ParameterizedTest
    @CsvSource({
            "abc.example.com, other.test",
            "evile4mc.link, e4mc.link",
            "e4mc.link, abc.e4mc.link"
    })
    void rejectsOtherDomains(String host, String resolver) {
        assertEquals(Optional.empty(), DialtoneResolver.ticketUri(host, resolver));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".", ".link", "e4mc.link/", "e4mc.link:443", "user@e4mc.link", "e4mc..link", "%s.link", "e4mc.link?a"})
    void rejectsMalformedResolvers(String resolver) {
        assertEquals(Optional.empty(), DialtoneResolver.ticketUri("abc.e4mc.link", resolver));
        assertEquals(Optional.empty(), DialtoneResolver.ticketUri(resolver, resolver));
    }

    @Test
    void buildsTheTicketUri() {
        assertEquals(
                Optional.of(URI.create("https://e4mc.link/.well-known/dialtone_ticket/abc.e4mc.link")),
                DialtoneResolver.ticketUri("abc.e4mc.link", "e4mc.link")
        );
    }
}
