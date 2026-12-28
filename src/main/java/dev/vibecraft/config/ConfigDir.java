package dev.vibecraft.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** config/vibecraft. Taken over once from the folder of an earlier version, which is left as it was. */
public final class ConfigDir {
    /** The mod's names before versions 3.0, 2.0 and 1.0, newest first. */
    private static final List<String> OLD_NAMES = List.of("vibecreator", "vibebuilding", "createpilot");

    private ConfigDir() {}

    public static synchronized Path open(Path configs) throws IOException {
        Path dir = configs.resolve("vibecraft");
        if (Files.exists(dir)) return dir;
        for (String name : OLD_NAMES) {
            Path old = configs.resolve(name);
            if (!Files.isDirectory(old)) continue;
            Files.createDirectories(dir.resolve("skills"));
            if (Files.exists(old.resolve("config.json"))) Files.copy(old.resolve("config.json"), dir.resolve("config.json"));
            if (Files.isDirectory(old.resolve("skills")))
                try (var files = Files.list(old.resolve("skills"))) { for (Path f : files.filter(Files::isRegularFile).toList()) Files.copy(f, dir.resolve("skills").resolve(f.getFileName())); }
            return dir;
        }
        Files.createDirectories(dir);
        return dir;
    }
}
