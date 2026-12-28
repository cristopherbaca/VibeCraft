package dev.vibecraft.config;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigDirTest {
    @Test void takesOverOldSettingsAlthoughAnotherFileCameFirst(@TempDir Path configs) throws Exception {
        Files.createDirectories(configs.resolve("vibecreator/skills"));
        Files.writeString(configs.resolve("vibecreator/config.json"), "{\"provider\": \"claude-code\"}");
        Files.writeString(configs.resolve("vibecreator/skills/a.md"), "old");
        Files.createDirectories(configs.resolve("vibecraft/skills"));
        Files.writeString(configs.resolve("vibecraft/equipment.json"), "{}");
        Files.writeString(configs.resolve("vibecraft/skills/a.md"), "new");
        Path dir = ConfigDir.open(configs);
        assertEquals("claude-code", PilotConfig.load(dir.resolve("config.json")).provider);
        assertEquals("new", Files.readString(dir.resolve("skills/a.md")));
    }

    @Test void leavesNewSettingsAlone(@TempDir Path configs) throws Exception {
        Files.createDirectories(configs.resolve("vibecreator"));
        Files.writeString(configs.resolve("vibecreator/config.json"), "{\"provider\": \"claude-code\"}");
        Files.createDirectories(configs.resolve("vibecraft"));
        Files.writeString(configs.resolve("vibecraft/connections.json"), "{}");
        assertFalse(Files.exists(ConfigDir.open(configs).resolve("config.json")));
    }
}
