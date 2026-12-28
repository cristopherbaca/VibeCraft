package dev.vibecraft.ai;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConnectionsTest {
    @TempDir Path dir;
    private Connections all;

    @BeforeEach void load() throws Exception { all = Connections.load(dir.resolve("connections.json")); }

    private Connection add(String id, String provider, String url) throws Exception {
        Connection c = new Connection();
        c.id = id; c.provider = provider; c.model = "m-" + id; c.baseUrl = url;
        all.save(c, null);
        return c;
    }

    @Test void takesOverOldSetup() throws Exception {
        assertTrue(all.isEmpty());
        assertTrue(all.adopt("api", "claude-opus-5-6"));
        assertFalse(all.adopt("claude-code", "x"));
        Connection c = Connections.load(dir.resolve("connections.json")).active();
        assertEquals("anthropic", c.provider);
        assertEquals("claude-opus-5-6", c.model);
    }

    @Test void switchesAndRemembers() throws Exception {
        add("a", "openai", "");
        add("b", "ollama", "");
        assertEquals("a", all.active().id);
        all.use("b");
        assertEquals("b", Connections.load(dir.resolve("connections.json")).active().id);
        assertThrows(AiException.class, () -> all.use("nope"));
        all.remove("b");
        assertEquals("a", all.active().id);
        assertFalse(Files.readString(dir.resolve("connections.json")).contains("m-b"));
    }

    @Test void refusesSecretsInHeaders() {
        Connection c = new Connection();
        c.id = "x"; c.provider = "custom"; c.baseUrl = "https://example.com/v1";
        c.headers.put("Authorization", "Bearer hidden");
        assertThrows(AiException.class, () -> all.save(c, null));
        assertTrue(all.all().isEmpty());
    }

    @Test void keepsABrokenFile() throws Exception {
        Files.writeString(dir.resolve("connections.json"), "{oops");
        assertTrue(Connections.load(dir.resolve("connections.json")).isEmpty());
        assertEquals("{oops", Files.readString(dir.resolve("connections.json.broken")));
    }

    @Test void routes() throws Exception {
        assertThrows(AiException.class, () -> ModelRouter.route(all, "hi", false));
        add("cloud", "openai", "");
        add("strong", "gemini", "");
        assertThrows(AiException.class, () -> ModelRouter.route(all, "hi", true), "private requests never go to a cloud model");
        add("local", "ollama", "");
        assertEquals(List.of("local"), ids("hi", true));
        assertEquals(List.of("cloud"), ids("build a castle", false));
        all.change(d -> { d.autoRoute = true; d.roles.put("chat", "local"); d.roles.put("engineering", "strong"); d.fallbacks.add("cloud"); });
        assertEquals(List.of("local", "cloud"), ids("how are you?", false));
        assertEquals(List.of("strong", "cloud"), ids("build a redstone elevator", false));
        assertEquals(List.of("strong", "cloud"), ids("construye un tren con vagones", false));
        assertEquals(List.of("cloud"), ids("hazme una casa", false));
        add("lan", "custom", "https://example.com/v1");
        assertEquals(List.of("local"), ids("secret", true));
    }

    private List<String> ids(String prompt, boolean isPrivate) throws AiException { return ModelRouter.route(all, prompt, isPrivate).chain().stream().map(c -> c.id).toList(); }

    @Test void testVerifiesToolCalling() throws Exception {
        try (FakeService s = new FakeService()) {
            Connection c = s.connection("ollama");
            String show = "{\"capabilities\":[\"completion\",\"tools\"],\"model_info\":{\"llama.context_length\":8192}}";
            s.replies.add(show);
            s.replies.add("{\"message\":{\"tool_calls\":[{\"function\":{\"name\":\"connection_check\",\"arguments\":{\"word\":\"obsidian\"}}}]},\"done\":true}\n");
            s.replies.add("{\"message\":{\"content\":\"lantern\"},\"done\":true}\n");
            var ok = Connections.test(c, () -> null);
            assertTrue(ok.ok() && ok.capabilities().toolsVerified && !ok.capabilities().needsTextTools());
            assertEquals(8192, ok.capabilities().contextTokens);

            s.replies.add(show); // claims tools, but only talks
            for (int i = 0; i < 2; i++) s.replies.add("{\"message\":{\"content\":\"Hello!\"},\"done\":true}\n");
            var chatOnly = Connections.test(c, () -> null);
            assertTrue(chatOnly.ok());
            assertFalse(chatOnly.capabilities().toolsVerified);

            s.replies.add("{\"capabilities\":[\"completion\"]}"); // no tools: through text
            s.replies.add("{\"message\":{\"content\":\"{\\\"tool\\\":\\\"connection_check\\\",\\\"arguments\\\":{\\\"word\\\":\\\"obsidian\\\"}}\"},\"done\":true}\n");
            s.replies.add("{\"message\":{\"content\":\"{\\\"answer\\\":\\\"lantern\\\"}\"},\"done\":true}\n");
            var text = Connections.test(c, () -> null);
            assertTrue(text.capabilities().toolsVerified && text.capabilities().needsTextTools());
        }
    }

    @Test void variableForOneProviderIsNotSentElsewhere() throws Exception {
        Connection c = add("x", "openai", "https://example.com/v1");
        assertNull(Connections.key(c).get());
    }
}
