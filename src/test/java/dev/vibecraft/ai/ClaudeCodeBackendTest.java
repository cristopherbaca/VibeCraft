package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;

/** Runs a small shell script in place of the real program, which is never started here. */
@DisabledOnOs(OS.WINDOWS)
@Timeout(30)
class ClaudeCodeBackendTest {
    private static final ToolRunner NO_TOOLS = new ToolRunner() {
        public JsonArray definitions() { return new JsonArray(); }
        public Result run(String name, JsonObject input) { return new Result("", false); }
    };

    @TempDir Path home;
    private final String realHome = System.getProperty("user.home");

    @BeforeEach void moveHome() { System.setProperty("user.home", home.toString()); }
    @AfterEach void restoreHome() { System.setProperty("user.home", realHome); }

    private void program(String script) throws Exception {
        Path file = home.resolve(".local/bin/claude");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "#!/bin/sh\n" + script);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"));
    }

    private static String run(java.util.function.BooleanSupplier cancelled) throws Exception {
        return new ClaudeCodeBackend().run(new AiBackend.Request("system ñ", "construye una montaña ⛰", "opus", "medium", 5), NO_TOOLS, cancelled);
    }

    @Test void passesEverythingOnAndCleansUp() throws Exception {
        program("""
                echo "$PWD" > "%1$s/where"
                cat mcp.json > "%1$s/mcp"
                cat system.txt > "%1$s/system"
                echo "$@" > "%1$s/arguments"
                echo 'some other output'
                echo '{"type":"assistant"}'
                printf '{"type":"result","result":"%%s"}\\n' "$(cat)"
                """.formatted(home));
        assertEquals("construye una montaña ⛰", run(() -> false));
        assertEquals("system ñ", Files.readString(home.resolve("system")));
        assertTrue(Files.readString(home.resolve("mcp")).contains("Bearer "));
        String arguments = Files.readString(home.resolve("arguments"));
        assertTrue(arguments.contains("--model opus --effort medium") && arguments.contains("--strict-mcp-config"), arguments);
        assertFalse(arguments.contains("Bearer"), "other programs can see the arguments");
        assertFalse(Files.exists(Path.of(Files.readString(home.resolve("where")).strip())), "the folder held an access token");
    }

    @Test void problemsAreReported() throws Exception {
        program("cat > /dev/null; echo '{\"type\":\"result\",\"is_error\":true,\"result\":\"limit reached\"}'");
        assertTrue(assertThrows(AiException.class, () -> run(() -> false)).getMessage().contains("limit reached"));
        program("cat > /dev/null");
        assertTrue(assertThrows(AiException.class, () -> run(() -> false)).getMessage().contains("without an answer"));
        program("cat > /dev/null; echo '{broken'");
        assertTrue(assertThrows(AiException.class, () -> run(() -> false)).getMessage().contains("does not understand"));
    }

    @Test void cancellingEndsTheProgram() throws Exception {
        program("cat > /dev/null; exec sleep 20");
        long start = System.nanoTime();
        assertThrows(InterruptedException.class, () -> run(() -> System.nanoTime() - start > 300_000_000L));
        assertTrue(System.nanoTime() - start < 10_000_000_000L);
    }
}
