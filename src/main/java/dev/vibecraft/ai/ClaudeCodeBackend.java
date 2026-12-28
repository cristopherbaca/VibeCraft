package dev.vibecraft.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.mcp.McpServer;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Optional backend for a player's own Claude Code install. Runs the unmodified program, which signs in by itself;
 * this class never reads, stores or forwards its credentials. All built-in tools are off, so the only thing it can
 * touch is the Minecraft tool server started for this one task.
 */
public final class ClaudeCodeBackend implements AiBackend {
    @Override
    public String run(Request request, ToolRunner tools, BooleanSupplier cancelled) throws AiException, InterruptedException {
        Path dir = null;
        Process process = null;
        try (McpServer mcp = new McpServer(tools)) {
            dir = Files.createTempDirectory("vibecraft"); // created owner-only on macOS and Linux
            Path config = dir.resolve("mcp.json");
            JsonObject server = new JsonObject();
            server.addProperty("type", "http");
            server.addProperty("url", mcp.url());
            JsonObject headers = new JsonObject();
            headers.addProperty("Authorization", "Bearer " + mcp.token());
            server.add("headers", headers);
            JsonObject servers = new JsonObject();
            servers.add("vibecraft", server);
            JsonObject root = new JsonObject();
            root.add("mcpServers", servers);
            Files.writeString(config, root.toString());
            Path system = dir.resolve("system.txt");
            Files.writeString(system, request.system());

            ProcessBuilder pb = new ProcessBuilder(executable().toString(), "-p",
                    "--output-format", "stream-json", "--verbose",
                    "--model", request.model(), "--effort", request.effort(),
                    "--system-prompt-file", system.toString(),
                    "--mcp-config", config.toString(), "--strict-mcp-config",
                    "--tools", "", "--allowedTools", "mcp__vibecraft",
                    "--setting-sources", "", "--disable-slash-commands", "--no-session-persistence");
            pb.directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            pb.environment().put("MCP_TOOL_TIMEOUT", "1800000");
            process = pb.start();
            try (var in = process.outputWriter()) { in.write(request.prompt()); }

            Process running = process;
            Thread watcher = Thread.ofPlatform().daemon().name("VibeCraft cancel watcher").start(() -> {
                while (running.isAlive()) {
                    if (cancelled.getAsBoolean()) { running.destroy(); return; }
                    try { Thread.sleep(200); } catch (InterruptedException e) { return; }
                }
            });
            JsonObject result = null;
            try (BufferedReader out = process.inputReader()) {
                for (String line; (line = out.readLine()) != null; ) {
                    if (!line.startsWith("{")) continue;
                    JsonObject event = JsonParser.parseString(line).getAsJsonObject();
                    if (event.has("type") && event.get("type").getAsString().equals("result")) result = event;
                    checkToolsConnected(event);
                }
            }
            watcher.interrupt();
            if (cancelled.getAsBoolean()) throw new InterruptedException();
            if (result == null) throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code stopped without an answer. Run \"claude\" in Terminal to check it is signed in.");
            String text = result.has("result") && !result.get("result").isJsonNull() ? result.get("result").getAsString() : "";
            if (result.has("is_error") && result.get("is_error").getAsBoolean())
                throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code reported a problem: " + (text.isBlank() ? "unknown error" : text));
            return text;
        } catch (IOException e) {
            if (cancelled.getAsBoolean()) throw new InterruptedException();
            throw new AiException(AiException.Kind.UNAVAILABLE, "Could not run Claude Code: " + e.getMessage());
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            deleteQuietly(dir);
        }
    }

    static String version() throws AiException {
        try {
            Process p = new ProcessBuilder(executable().toString(), "--version").redirectErrorStream(true).start();
            if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code did not respond."); }
            return new String(p.getInputStream().readAllBytes()).strip();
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
        if (path != null) for (String d : path.split(java.io.File.pathSeparator)) {
            Path p = Path.of(d, "claude");
            if (!d.isBlank() && Files.isExecutable(p)) return p;
        }
        throw new AiException(AiException.Kind.UNAVAILABLE, "Claude Code is not installed on this computer.");
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) return;
        try {
            for (String f : List.of("mcp.json", "system.txt")) Files.deleteIfExists(dir.resolve(f));
            Files.deleteIfExists(dir);
        } catch (IOException ignored) { }
    }
}
