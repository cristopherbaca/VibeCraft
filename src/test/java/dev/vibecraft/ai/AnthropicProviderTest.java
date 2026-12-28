package dev.vibecraft.ai;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;

import java.net.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class AnthropicProviderTest {
    private FakeService service;
    private Connection c;
    private Deque<String> replies;
    private List<String> calls;

    @BeforeEach void start() throws Exception { service = new FakeService(); c = service.connection("anthropic"); replies = service.replies; calls = service.calls; }
    @AfterEach void stop() { service.close(); }

    private static String sse(String stop, String... events) {
        return "event: x\n" + String.join("", Arrays.stream(events).map(e -> "data: " + e + "\n\n").toList())
                + "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"" + stop + "\"}}\n\ndata: {\"type\":\"message_stop\"}\n\n";
    }
    private static final String TOOL = "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"tool_use\",\"id\":\"t1\",\"name\":\"place\",\"input\":{}}}";
    private static String part(String p) { return "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"" + p + "\"}}"; }
    private static String text(String t) { return "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"" + t + "\"}}"; }

    private String run() throws Exception { return service.run(c, "secret-key"); }
    private JsonObject request(int i) { return service.posts().get(i).body(); }

    @Test void runsToolsAndKeepsHistory() throws Exception {
        replies.add(sse("tool_use", TOOL, part("{\\\"x\\\":"), part("1}")));
        replies.add(sse("end_turn", text("Built.")));
        assertEquals("Built.", run());
        assertEquals(List.of("place{\"x\":1}"), calls);
        JsonArray second = request(1).getAsJsonArray("messages");
        assertEquals("t1", second.get(2).getAsJsonObject().getAsJsonArray("content").get(0).getAsJsonObject().get("tool_use_id").getAsString());
        assertEquals(request(0).getAsJsonArray("messages").get(0), second.get(0));
    }
    @Test void cutOffStreamNeverRunsTools() { replies.add("data: " + TOOL + "\n\n"); assertThrows(AiException.class, this::run); assertTrue(calls.isEmpty()); }
    @Test void cutOffToolCallIsNotEchoed() throws Exception {
        replies.add(sse("max_tokens", TOOL, part("{\\\"x\\\":")));
        replies.add(sse("end_turn", text("ok")));
        assertEquals("ok", run());
        assertFalse(request(1).toString().contains("t1"));
    }
    @Test void retriesErrorInsideStream() throws Exception {
        replies.add("data: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}\n\n");
        replies.add(sse("end_turn", text("ok")));
        assertEquals("ok", run());
    }
    @Test @Timeout(20) void cancelEndsStalledReply() throws Exception {
        try (var silent = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread.ofVirtual().start(() -> { try { var s = silent.accept(); s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 9999\r\n\r\ndata: {\"type\":\"ping\"}\n\n".getBytes()); s.getOutputStream().flush(); } catch (Exception ignored) { } });
            long t0 = System.nanoTime();
            ToolRunner none = new ToolRunner() { public JsonArray definitions() { return new JsonArray(); } public Result run(String n, JsonObject i) { return null; } };
            assertThrows(InterruptedException.class, () -> silent(silent.getLocalPort())
                    .run(new AiBackend.Request("s", "hi", "m", "medium", 5), none, () -> System.nanoTime() - t0 > 1_500_000_000L));
        }
    }
    @Test void retriesOverload() throws Exception { replies.add("529 {}"); replies.add(sse("end_turn", text("ok"))); assertEquals("ok", run()); }
    @Test void explainsBadKey() { replies.add("401 {}"); assertTrue(assertThrows(AiException.class, this::run).getMessage().contains("/vibe setup")); }
    @Test void explainsRefusal() { replies.add(sse("refusal")); assertTrue(assertThrows(AiException.class, this::run).getMessage().contains("declined")); }
    @Test void dropsDeclinedModelsBlocks() {
        assertEquals(3, AnthropicProvider.echoable(JsonParser.parseString("[{type:'thinking'},{type:'text'},{type:'tool_use'},{type:'fallback'},{type:'tool_use'}]").getAsJsonArray()).size());
    }
    private AiBackend silent(int port) throws AiException { c.baseUrl = "http://127.0.0.1:" + port; return c.provider().backend(c, () -> "k"); }

    @Test void sendsKeyAndCurrentFeatures() throws Exception {
        replies.add(sse("end_turn", text("ok")));
        run();
        assertEquals("secret-key", service.posts().get(0).header("x-api-key"));
        assertEquals("adaptive", request(0).getAsJsonObject("thinking").get("type").getAsString());
        assertEquals("medium", request(0).getAsJsonObject("output_config").get("effort").getAsString());
        assertEquals("default", request(0).get("fallbacks").getAsString());
    }
    @Test void leavesOutWhatTheModelDoesNotSupport() throws Exception {
        c.capabilities.effort = false;
        replies.add("400 {\"error\":{\"message\":\"fallbacks: not supported for this model\"}}");
        replies.add(sse("end_turn", text("ok")));
        assertEquals("ok", run());
        assertFalse(request(1).has("fallbacks") || request(1).has("thinking") || request(1).has("output_config"));
    }
    @Test void brokenArgumentsAreReportedNotRun() throws Exception {
        replies.add(sse("tool_use", TOOL, part("{\\\"x\\\":")));
        replies.add(sse("end_turn", text("ok")));
        assertEquals("ok", run());
        assertTrue(calls.isEmpty());
        assertTrue(request(1).toString().contains("not valid JSON"));
    }
    @Test void listsModelsWithAbilities() throws Exception {
        service.pages.put("/v1/models", "{\"data\":[{\"id\":\"m\",\"display_name\":\"Model M\",\"max_input_tokens\":1000000,\"max_tokens\":64000,\"capabilities\":{\"effort\":{\"supported\":false},\"thinking\":{\"types\":{\"adaptive\":{\"supported\":false}}},\"image_input\":{\"supported\":true}}}]}");
        ModelInfo m = c.provider().models(c, () -> "k").getFirst();
        assertEquals("Model M", m.name());
        assertEquals(1000000, m.capabilities().contextTokens);
        assertFalse(m.capabilities().effort);
        assertTrue(m.capabilities().vision);
    }
}
