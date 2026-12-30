package dev.vibecraft.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.vibecraft.ai.ToolRunner;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Minimal MCP server (Streamable HTTP, stateless JSON responses). It listens only on the loopback interface and needs a
 * token. One exists for each Claude Code task, with a random port and token; {@link ExternalMcp} is the lasting one.
 */
public final class McpServer implements AutoCloseable {
    private static final int MAX_BODY = 4 * 1024 * 1024;
    private static final String PROTOCOL = "2025-06-18";

    private final HttpServer server;
    private final ExecutorService executor;
    private final ToolRunner tools;
    private final String token;

    public McpServer(ToolRunner tools) throws IOException { this(tools, 0, random()); }

    private static String random() {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        return HexFormat.of().formatHex(secret);
    }

    /** @param port 0 for any free one */
    McpServer(ToolRunner tools, int port, String token) throws IOException {
        this.tools = tools;
        this.token = token;
        // Not getLoopbackAddress(): Minecraft prefers IPv6, which would make that ::1 and not match url().
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port), 0);
        executor = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().name("VibeCraft MCP ", 0).factory());
        server.setExecutor(executor);
        server.createContext("/mcp", this::handle);
        server.start();
    }

    public String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp"; }
    public String token() { return token; }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            // A browser page must never be able to drive the game, even if it guesses the port.
            if (x.getRequestHeaders().containsKey("Origin")) { status(x, 403); return; }
            String auth = x.getRequestHeaders().getFirst("Authorization");
            if (auth == null || !MessageDigest.isEqual(auth.getBytes(StandardCharsets.UTF_8), ("Bearer " + token).getBytes(StandardCharsets.UTF_8))) {
                status(x, 401);
                return;
            }
            if (!x.getRequestMethod().equals("POST")) { status(x, 405); return; }
            byte[] body = x.getRequestBody().readNBytes(MAX_BODY + 1);
            if (body.length > MAX_BODY) { status(x, 413); return; }

            JsonObject request;
            try {
                request = JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (RuntimeException | StackOverflowError e) {
                status(x, 400);
                return;
            }
            if (!request.has("id")) { status(x, 202); return; } // notification
            JsonObject response = new JsonObject();
            response.addProperty("jsonrpc", "2.0");
            response.add("id", request.get("id"));
            try { dispatch(request, response); }
            catch (RuntimeException e) { // fields of the wrong type
                response.remove("result");
                response.add("error", error(-32602, "Invalid request: " + e.getMessage()));
            }
            byte[] out = response.toString().getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Content-Type", "application/json");
            x.sendResponseHeaders(200, out.length);
            x.getResponseBody().write(out);
        }
    }

    private void dispatch(JsonObject request, JsonObject response) {
        String method = request.has("method") ? request.get("method").getAsString() : "";
        JsonObject params = request.has("params") && request.get("params").isJsonObject() ? request.getAsJsonObject("params") : new JsonObject();
        JsonObject result = new JsonObject();
        switch (method) {
            case "initialize" -> {
                result.addProperty("protocolVersion", params.has("protocolVersion") ? params.get("protocolVersion").getAsString() : PROTOCOL);
                JsonObject caps = new JsonObject();
                caps.add("tools", new JsonObject());
                result.add("capabilities", caps);
                JsonObject info = new JsonObject();
                info.addProperty("name", "vibecraft");
                info.addProperty("version", "1");
                result.add("serverInfo", info);
            }
            case "ping" -> { }
            case "tools/list" -> {
                JsonArray list = new JsonArray();
                for (JsonElement e : tools.definitions()) {
                    JsonObject t = e.getAsJsonObject().deepCopy();
                    t.add("inputSchema", t.remove("input_schema"));
                    JsonObject facts = tools.annotations(t.get("name").getAsString());
                    if (facts != null) t.add("annotations", facts);
                    list.add(t);
                }
                result.add("tools", list);
            }
            case "tools/call" -> {
                JsonObject args = params.has("arguments") && params.get("arguments").isJsonObject() ? params.getAsJsonObject("arguments") : new JsonObject();
                ToolRunner.Result r = tools.run(params.has("name") ? params.get("name").getAsString() : "", args);
                JsonObject text = new JsonObject();
                text.addProperty("type", "text");
                text.addProperty("text", r.text());
                JsonArray content = new JsonArray();
                content.add(text);
                result.add("content", content);
                result.addProperty("isError", r.error());
            }
            default -> {
                response.add("error", error(-32601, "Method not found"));
                return;
            }
        }
        response.add("result", result);
    }

    private static JsonObject error(int code, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("code", code);
        o.addProperty("message", message);
        return o;
    }

    private static void status(HttpExchange x, int code) throws IOException { x.sendResponseHeaders(code, -1); }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
