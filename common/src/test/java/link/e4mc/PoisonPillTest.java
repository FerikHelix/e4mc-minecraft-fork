package link.e4mc;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class PoisonPillTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "https://github.com/FerikHelix/e4mc-minecraft-fork/releases/download/v6.2.4/e4mc-fabric-6.2.4.jar",
            "https://release-assets.githubusercontent.com/github-production-release-asset/1507370332/547c02e8?sp=r",
            "https://cdn.modrinth.com/data/qANg5Jrr/versions/a/e4mc.jar",
            "https://mediafilez.forgecdn.net/files/1/2/e4mc.jar",
            "https://www.curseforge.com/minecraft/mc-mods/e4mc",
            "https://maven.is-quite.gay/link/e4mc/e4mc.jar\r"
    })
    void knowsWhereReleasesArePublished(String url) {
        assertTrue(PoisonPill.isKnownSource(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://release-assets.githubusercontent.com/github-production-release-asset/212613049/547c02e8?sp=r",
            "https://release-assets.githubusercontent.com/github-production-release-asset/15073703321/547c02e8",
            "https://github.com/someone/e4mc-minecraft-fork/releases/download/v6.2.4/e4mc.jar",
            "https://github.com/FerikHelix/e4mc-minecraft-fork/files/1/e4mc.jar",
            "https://cdn.modrinth.com.example.com/e4mc.jar",
            "http://cdn.modrinth.com/e4mc.jar",
            "about:internet",
            ""
    })
    void doesNotKnowOtherSources(String url) {
        assertFalse(PoisonPill.isKnownSource(url));
    }
}
