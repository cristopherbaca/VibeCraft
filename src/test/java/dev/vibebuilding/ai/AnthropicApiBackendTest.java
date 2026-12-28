package dev.vibebuilding.ai;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;

import java.net.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class AnthropicApiBackendTest {
    private HttpServer server;
    private final List<JsonObject> requests = Collections.synchronizedList(new ArrayList<>());
    private final Deque<Object> replies = new ArrayDeque<>();
    private final List<String> calls = new ArrayList<>();

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            requests.add(JsonParser.parseString(new String(x.getRequestBody().readAllBytes())).getAsJsonObject());
            Object r = replies.poll();
            byte[] b = (r instanceof Integer ? "{\"error\":{\"message\":\"nope\"}}" : (String) r).getBytes();
            x.sendResponseHeaders(r instanceof Integer i ? i : 200, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
    }
    @AfterEach void stop() { server.stop(0); }

    private static String sse(String stop, String... events) {
        return "event: x\n" + String.join("", Arrays.stream(events).map(e -> "data: " + e + "\n\n").toList())
                + "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"" + stop + "\"}}\n\ndata: {\"type\":\"message_stop\"}\n\n";
    }
    private static final String TOOL = "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"tool_use\",\"id\":\"t1\",\"name\":\"place\",\"input\":{}}}";
    private static String part(String p) { return "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"" + p + "\"}}"; }
    private static String text(String t) { return "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"" + t + "\"}}"; }

    private String run() throws Exception {
        ToolRunner tools = new ToolRunner() {
            public JsonArray definitions() { return JsonParser.parseString("[{name:'place'}]").getAsJsonArray(); }
            public Result run(String n, JsonObject in) { calls.add(n + in); return new Result("done", false); }
        };
        return new AnthropicApiBackend(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), () -> "k").run(new AiBackend.Request("sys", "hi", "m", "medium", 5), tools, () -> false);
    }

    @Test void runsToolsAndKeepsHistory() throws Exception {
        replies.add(sse("tool_use", TOOL, part("{\\\"x\\\":"), part("1}")));
        replies.add(sse("end_turn", text("Built.")));
        assertEquals("Built.", run());
        assertEquals(List.of("place{\"x\":1}"), calls);
        JsonArray second = requests.get(1).getAsJsonArray("messages");
        assertEquals("t1", second.get(2).getAsJsonObject().getAsJsonArray("content").get(0).getAsJsonObject().get("tool_use_id").getAsString());
        assertEquals(requests.get(0).getAsJsonArray("messages").get(0), second.get(0));
    }
    @Test void cutOffStreamNeverRunsTools() { replies.add("data: " + TOOL + "\n\n"); assertThrows(AiException.class, this::run); assertTrue(calls.isEmpty()); }
    @Test void cutOffToolCallIsNotEchoed() throws Exception {
        replies.add(sse("max_tokens", TOOL, part("{\\\"x\\\":")));
        replies.add(sse("end_turn", text("ok")));
        assertEquals("ok", run());
        assertFalse(requests.get(1).toString().contains("t1"));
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
            assertThrows(InterruptedException.class, () -> new AnthropicApiBackend(URI.create("http://127.0.0.1:" + silent.getLocalPort()), () -> "k")
                    .run(new AiBackend.Request("s", "hi", "m", "medium", 5), none, () -> System.nanoTime() - t0 > 1_500_000_000L));
        }
    }
    @Test void retriesOverload() throws Exception { replies.add(529); replies.add(sse("end_turn", text("ok"))); assertEquals("ok", run()); }
    @Test void explainsBadKey() { replies.add(401); assertTrue(assertThrows(AiException.class, this::run).getMessage().contains("/claude setup")); }
    @Test void explainsRefusal() { replies.add(sse("refusal")); assertTrue(assertThrows(AiException.class, this::run).getMessage().contains("declined")); }
    @Test void dropsDeclinedModelsBlocks() {
        assertEquals(3, AnthropicApiBackend.echoable(JsonParser.parseString("[{type:'thinking'},{type:'text'},{type:'tool_use'},{type:'fallback'},{type:'tool_use'}]").getAsJsonArray()).size());
    }
}
