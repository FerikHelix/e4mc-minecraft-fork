package link.e4mc;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class PoisonPill {
    private static final String[] KNOWN_SOURCES = {
            "https://mediafilez.forgecdn.net/",
            "https://cdn.modrinth.com/",
            "https://modrinth.com/",
            "https://www.curseforge.com/",
            "https://legacy.curseforge.com/",
            "https://maven.is-quite.gay/",
            // Releases of this fork. Downloads redirect to storage shared by all of GitHub, where only the numeric ID of
            // the repository tells them apart. Forks of this fork have to replace both
            "https://github.com/FerikHelix/e4mc-minecraft-fork/releases/download/",
            "https://release-assets.githubusercontent.com/github-production-release-asset/1507370332/"
    };

    static boolean isKnownSource(String url) {
        for (var source : KNOWN_SOURCES) {
            if (url.startsWith(source)) {
                return true;
            }
        }
        return false;
    }

    public static boolean checkMotw() {
        if (System.getProperty("os.name").startsWith("Windows")) {
            var path = Agnos.jarPath();
            var motwPath = path + ":Zone.Identifier";
            try(FileInputStream inputStream = new FileInputStream(motwPath)) {
                String hidden = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
                for (var line: hidden.split("\n")) {
                    if (line.startsWith("HostUrl=") && !isKnownSource(line.substring("HostUrl=".length()))) {
                        return false;
                    }
                }
            } catch (IOException ignored) {}
        }
        return true;
    }
}
