package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.*;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The adapters other than Claude's, each against a stand-in for its service. */
class ProvidersTest {
    private FakeService service;

    @BeforeEach void start() throws Exception { service = new FakeService(); }
    @AfterEach void stop() { service.close(); }

    private JsonObject post(int i) { return service.posts().get(i).body(); }
    private static String events(String... data) { return String.join("", java.util.Arrays.stream(data).map(d -> "data: " + d + "\n\n").toList()); }

    @Test void openAiRunsToolsAndReturnsReasoningUnchanged() throws Exception {
        Connection c = service.connection("openai");
        service.replies.add(events("{\"type\":\"response.output_item.done\",\"item\":{\"type\":\"reasoning\",\"id\":\"rs1\",\"encrypted_content\":\"abc\",\"summary\":[]}}",
                "{\"type\":\"response.output_item.done\",\"item\":{\"type\":\"function_call\",\"id\":\"fc1\",\"call_id\":\"c1\",\"name\":\"place\",\"arguments\":\"{\\\"x\\\":1}\"}}",
                "{\"type\":\"response.completed\",\"response\":{\"status\":\"completed\",\"error\":null}}"));
        service.replies.add(events("{\"type\":\"response.output_item.done\",\"item\":{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Built.\"}]}}", "{\"type\":\"response.completed\",\"response\":{}}"));
        assertEquals("Built.", service.run(c, "sk-test"));
        assertEquals(List.of("place{\"x\":1}"), service.calls);
        assertEquals("Bearer sk-test", service.posts().get(0).header("Authorization"));
        assertFalse(post(0).get("store").getAsBoolean());
        JsonArray input = post(1).getAsJsonArray("input");
        assertEquals("abc", input.get(1).getAsJsonObject().get("encrypted_content").getAsString());
        assertEquals("c1", input.get(3).getAsJsonObject().get("call_id").getAsString());
        assertEquals("done", input.get(3).getAsJsonObject().get("output").getAsString());
    }

    @Test void openAiModelsWithoutReasoningStillWork() throws Exception {
        service.replies.add("400 {\"error\":{\"message\":\"Encrypted content is not supported with this model.\"}}");
        service.replies.add("400 {\"error\":{\"message\":\"Unsupported parameter: 'reasoning.effort' is not supported with this model.\"}}");
        service.replies.add(events("{\"type\":\"response.output_item.done\",\"item\":{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"ok\"}]}}", "{\"type\":\"response.completed\",\"response\":{}}"));
        assertEquals("ok", service.run(service.connection("openai"), "k-test"));
        assertFalse(post(2).has("reasoning") || post(2).has("include"));
    }

    @Test void geminiRunsToolsAndReturnsSignaturesUnchanged() throws Exception {
        service.replies.add("{\"status\":\"requires_action\",\"steps\":[{\"type\":\"thought\",\"signature\":\"sig\"},{\"type\":\"function_call\",\"id\":\"f1\",\"name\":\"place\",\"arguments\":{\"x\":2},\"signature\":\"s2\"}]}");
        service.replies.add("{\"status\":\"completed\",\"steps\":[{\"type\":\"model_output\",\"content\":[{\"type\":\"text\",\"text\":\"Built.\"}]}]}");
        assertEquals("Built.", service.run(service.connection("gemini"), "g-key"));
        assertEquals(List.of("place{\"x\":2}"), service.calls);
        assertEquals("/interactions", service.posts().get(0).path());
        assertEquals("g-key", service.posts().get(0).header("x-goog-api-key"));
        assertEquals("sys", post(0).get("system_instruction").getAsString());
        JsonArray input = post(1).getAsJsonArray("input");
        assertEquals("sig", input.get(1).getAsJsonObject().get("signature").getAsString());
        assertEquals("s2", input.get(2).getAsJsonObject().get("signature").getAsString());
        assertEquals("f1", input.get(3).getAsJsonObject().get("call_id").getAsString());
    }

    @Test void geminiListsAllPagesOfChatModels() throws Exception {
        service.pages.put("/models", "{\"models\":[{\"name\":\"models/gemini-x\",\"displayName\":\"Gemini X\",\"inputTokenLimit\":1000,\"supportedGenerationMethods\":[\"generateContent\"]},{\"name\":\"models/text-embedding\",\"supportedGenerationMethods\":[\"embedContent\"]}]}");
        Connection c = service.connection("gemini");
        assertEquals(List.of("gemini-x"), c.provider().models(c, () -> "k").stream().map(ModelInfo::id).toList());
    }

    @Test void ollamaNeedsNoKeyAndAsksForEnoughContext() throws Exception {
        Connection c = service.connection("ollama");
        c.baseUrl += "/v1/"; // as copied from other programs
        service.replies.add("{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":[{\"function\":{\"name\":\"place\",\"arguments\":{\"x\":3}}}]},\"done\":false}\n{\"message\":{\"content\":\"\"},\"done\":true,\"done_reason\":\"stop\"}\n");
        service.replies.add("{\"message\":{\"content\":\"Bui\"},\"done\":false}\n{\"message\":{\"content\":\"lt.\"},\"done\":true,\"done_reason\":\"stop\"}\n");
        assertEquals("Built.", service.run(c, null));
        assertEquals(List.of("place{\"x\":3}"), service.calls);
        assertNull(service.posts().get(0).header("Authorization"));
        assertEquals("/api/chat", service.posts().get(0).path());
        assertTrue(post(0).getAsJsonObject("options").get("num_ctx").getAsInt() >= 32768);
        assertEquals("place", post(1).getAsJsonArray("messages").get(3).getAsJsonObject().get("tool_name").getAsString());
    }

    @Test void chatCompletionsJoinsStreamedCalls() throws Exception {
        for (String provider : List.of("custom", "lmstudio")) {
            service.calls.clear();
            service.seen.clear();
            service.replies.add(events("{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"type\":\"function\",\"extra_content\":{\"s\":1},\"function\":{\"name\":\"place\",\"arguments\":\"{\\\"x\\\"\"}}]}}]}",
                    "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\":4}\"}}]}}]}", "{\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}", "[DONE]"));
            service.replies.add(events("{\"choices\":[{\"delta\":{\"content\":\"Built.\"},\"finish_reason\":\"stop\"}]}", "[DONE]"));
            assertEquals("Built.", service.run(service.connection(provider), null));
            assertEquals(List.of("place{\"x\":4}"), service.calls);
            assertEquals(provider.equals("custom") ? "/chat/completions" : "/v1/chat/completions", service.posts().get(0).path());
            JsonArray messages = post(1).getAsJsonArray("messages");
            assertTrue(messages.get(2).toString().contains("extra_content"));
            assertEquals("c1", messages.get(3).getAsJsonObject().get("tool_call_id").getAsString());
        }
    }

    @Test void lmStudioTellsAbilitiesAndLoadedContext() throws Exception {
        service.pages.put("/api/v1/models", "{\"models\":[{\"type\":\"llm\",\"key\":\"m\",\"display_name\":\"M\",\"max_context_length\":100000,\"loaded_instances\":[{\"id\":\"m\",\"config\":{\"context_length\":4096}}],\"capabilities\":{\"vision\":false,\"trained_for_tool_use\":true}},{\"type\":\"embedding\",\"key\":\"e\"}]}");
        Connection c = service.connection("lmstudio");
        List<ModelInfo> models = c.provider().models(c, () -> null);
        assertEquals(1, models.size());
        assertEquals(4096, models.getFirst().capabilities().contextTokens);
        assertTrue(models.getFirst().capabilities().tools);
    }

    @Test void modelsWithoutToolCallingGetThemThroughText() throws Exception {
        Connection c = service.connection("custom");
        c.capabilities.tools = false;
        service.replies.add(events("{\"choices\":[{\"delta\":{\"content\":\"Sure! {\\\"tool\\\":\\\"place\\\",\\\"arguments\\\":{\\\"x\\\":5}}\"},\"finish_reason\":\"stop\"}]}"));
        service.replies.add(events("{\"choices\":[{\"delta\":{\"content\":\"{\\\"answer\\\":\\\"Built.\\\"}\"},\"finish_reason\":\"stop\"}]}"));
        assertEquals("Built.", service.run(c, null));
        assertEquals(List.of("place{\"x\":5}"), service.calls);
        assertFalse(post(0).has("tools"));
        assertTrue(post(0).toString().contains("HOW TO USE TOOLS"));
    }

    @Test void textAnswersAreNotMistakenForTools() {
        assertEquals("just text {with} braces", TextToolSession.parse("just text {with} braces").text());
        assertNotNull(TextToolSession.parse("{\"tool\":\"a\",\"arguments\":[1]}").calls().getFirst().problem());
    }

    @Test void keysNeverAppearInErrors() {
        service.replies.add("400 {\"error\":{\"message\":\"bad key my-secret-key-123 or sk-abcdefghijk\"}}");
        String m = assertThrows(AiException.class, () -> service.run(service.connection("custom"), "my-secret-key-123")).getMessage();
        assertFalse(m.contains("my-secret") || m.contains("abcdef"), m);
    }

    @Test void keysAreNotSentUnencryptedToTheInternet() {
        Connection c = service.connection("custom");
        c.baseUrl = "http://example.com/v1";
        assertTrue(assertThrows(AiException.class, () -> c.provider().backend(c, () -> "key")).getMessage().contains("https"));
        assertTrue(Http.isLocal("http://192.168.1.4:1234") && Http.isLocal("http://[::1]:1") && !Http.isLocal("http://8.8.8.8") && !Http.isLocal("https://127.0.0.1.example.com"));
        assertFalse(Http.allowedHeader("Authorization") || Http.allowedHeader("X-Api-Key") || Http.allowedHeader("Cookie"));
        assertTrue(Http.allowedHeader("HTTP-Referer"));
    }

    @Test void missingKeyIsExplained() {
        assertTrue(assertThrows(AiException.class, () -> service.run(service.connection("openai"), null)).getMessage().contains("No API key"));
        assertTrue(service.seen.isEmpty());
    }

    @Test void stoppedServerIsReportedAtOnce() {
        Connection c = service.connection("ollama");
        service.close();
        AiException e = assertTimeout(java.time.Duration.ofSeconds(3), () -> assertThrows(AiException.class, () -> service.run(c, null)));
        assertTrue(e.worthFallback() && e.getMessage().contains("Is it running?"), e.getMessage());
    }

    @Test void anErrorThatNeverEndsCanBeCancelled() throws Exception {
        var release = new java.util.concurrent.CountDownLatch(1);
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            x.sendResponseHeaders(400, 0);
            x.getResponseBody().write("{\"error\":".getBytes());
            x.getResponseBody().flush();
            try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            x.close();
        });
        server.start();
        try {
            Connection c = service.connection("custom");
            c.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            long start = System.nanoTime();
            AiBackend.Request request = new AiBackend.Request("sys", "hi", "m", "medium", 5);
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> assertThrows(InterruptedException.class,
                    () -> c.provider().backend(c, () -> null).run(request, service.tools, () -> System.nanoTime() - start > 500_000_000L)));
        } finally {
            release.countDown();
            server.stop(0);
        }
    }
}
