package dev.vibecraft.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.mcp.McpServer;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static dev.vibecraft.ai.Wire.bool;
import static dev.vibecraft.ai.Wire.obj;
import static dev.vibecraft.ai.Wire.str;

/**
 * Optional backend for a player's own Claude Code install. Runs the unmodified program, which signs in by itself;
 * this class never reads, stores or forwards its credentials. All built-in tools are off, so the only thing it can
 * touch is the Minecraft tool server started for this one task.
 */
public final class ClaudeCodeBackend implements AiBackend {
    private static final String CONFIG_FILE = "mcp.json", SYSTEM_FILE = "system.txt";
    /** A single call may wait for a question to the player, or place a million blocks. */
    private static final String TOOL_TIMEOUT_MS = "1800000";

    @Override
    public String run(Request request, ToolRunner tools, BooleanSupplier cancelled) throws AiException, InterruptedException {
        Path dir = null;
        Process process = null;
        try (McpServer mcp = new McpServer(tools)) {
            dir = Files.createTempDirectory("vibecraft"); // created owner-only on macOS and Linux
            process = start(request, mcp, dir);
            try (var in = process.outputWriter(StandardCharsets.UTF_8)) { in.write(request.prompt()); }
            Thread watcher = stopWhenCancelled(process, cancelled);
            JsonObject result;
            try { result = result(process); } finally { watcher.interrupt(); }
            if (cancelled.getAsBoolean()) throw new InterruptedException();
            return answer(result);
        } catch (IOException e) {
            if (cancelled.getAsBoolean()) throw new InterruptedException();
            throw new AiException(AiException.Kind.UNAVAILABLE, "Could not run Claude Code: " + e.getMessage());
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            deleteQuietly(dir);
        }
    }

    private static Process start(Request request, McpServer mcp, Path dir) throws IOException, AiException {
        Path config = dir.resolve(CONFIG_FILE), system = dir.resolve(SYSTEM_FILE);
        // The token is in this file and not in the arguments, which other programs can see.
        JsonObject server = obj("type", "http", "url", mcp.url(), "headers", obj("Authorization", "Bearer " + mcp.token()));
        Files.writeString(config, obj("mcpServers", obj("vibecraft", server)).toString());
        Files.writeString(system, request.system());
        ProcessBuilder pb = new ProcessBuilder(executable().toString(), "-p",
                "--output-format", "stream-json", "--verbose",
                "--model", request.model(), "--effort", request.effort(),
                "--system-prompt-file", system.toString(),
                "--mcp-config", config.toString(), "--strict-mcp-config",
                "--tools", "", "--allowedTools", "mcp__vibecraft",
                "--setting-sources", "", "--disable-slash-commands", "--no-session-persistence");
        pb.directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.environment().put("MCP_TOOL_TIMEOUT", TOOL_TIMEOUT_MS);
        return pb.start();
    }

    private static Thread stopWhenCancelled(Process process, BooleanSupplier cancelled) {
        return Thread.ofPlatform().daemon().name("VibeCraft cancel watcher").start(() -> {
            while (process.isAlive()) {
                if (cancelled.getAsBoolean()) { process.destroy(); return; }
                try { Thread.sleep(200); } catch (InterruptedException e) { return; }
            }
        });
    }

    /** Reads until the program ends. @return its last "result" event, or null */
    private static JsonObject result(Process process) throws IOException, AiException {
        JsonObject result = null;
        try (BufferedReader out = process.inputReader(StandardCharsets.UTF_8)) {
            for (String line; (line = out.readLine()) != null; ) {
                if (!line.startsWith("{")) continue;
                JsonObject event;
                try { event = JsonParser.parseString(line).getAsJsonObject(); }
                catch (JsonParseException e) { throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code sent an answer VibeCraft does not understand."); }
                if (str(event, "type").equals("result")) result = event;
                checkToolsConnected(event);
            }
        }
        return result;
    }

    private static String answer(JsonObject result) throws AiException {
        if (result == null) throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code stopped without an answer. Run \"claude\" in Terminal to check it is signed in.");
        String text = str(result, "result");
        if (Boolean.TRUE.equals(bool(result, "is_error")))
            throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code reported a problem: " + (text.isBlank() ? "unknown error" : text));
        return text;
    }

    static String version() throws AiException {
        try {
            Process p = new ProcessBuilder(executable().toString(), "--version").redirectErrorStream(true).start();
            if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code did not respond."); }
            return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new AiException(AiException.Kind.UNAVAILABLE, "Could not run Claude Code: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("Interrupted");
        }
    }

    /** Without its tools the model could only talk about building, so stop at once and say why. */
    static void checkToolsConnected(JsonObject event) throws AiException {
        if (!event.has("mcp_servers") || !event.has("tools")) return;
        for (var tool : event.getAsJsonArray("tools")) if (tool.getAsString().startsWith("mcp__vibecraft__")) return;
        String status = "missing";
        for (var server : event.getAsJsonArray("mcp_servers")) status = server.getAsJsonObject().get("status").getAsString();
        if (!status.equals("pending")) throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code could not use the building tools (connection: " + status + ").");
        VibeCraft.LOGGER.warn("Claude Code started before the building tools were connected");
    }

    public static boolean isInstalled() {
        try { executable(); return true; } catch (AiException e) { return false; }
    }

    // Apps started from the macOS Dock do not inherit the Terminal's PATH, so check the usual install locations too.
    private static Path executable() throws AiException {
        String home = System.getProperty("user.home");
        for (Path p : List.of(Path.of(home, ".local/bin/claude"), Path.of(home, ".claude/local/claude"),
                Path.of("/opt/homebrew/bin/claude"), Path.of("/usr/local/bin/claude")))
            if (Files.isExecutable(p)) return p;
        String path = System.getenv("PATH");
        if (path != null) for (String d : path.split(File.pathSeparator)) {
            Path p = Path.of(d, "claude");
            if (!d.isBlank() && Files.isExecutable(p)) return p;
        }
        throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code is not installed on this computer.");
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) return;
        try {
            for (String f : List.of(CONFIG_FILE, SYSTEM_FILE)) Files.deleteIfExists(dir.resolve(f));
            Files.deleteIfExists(dir);
        } catch (IOException e) { VibeCraft.LOGGER.warn("The temporary folder {} could not be deleted", dir, e); }
    }
}
