package dev.vibecraft.gametest;

import com.sun.net.httpserver.HttpServer;
import dev.vibecraft.ai.Connection;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The chat with a stand-in for an AI service, through the real command, router, adapter and tools. */
@GameTestHolder(VibeCraft.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AiGameTests {
    private AiGameTests() {}

    private static Connection connection(String id, int port) {
        Connection c = new Connection();
        c.id = c.name = id;
        c.provider = "custom";
        c.model = "test-model";
        c.baseUrl = "http://127.0.0.1:" + port;
        return c;
    }

    @GameTest(template = "empty", timeoutTicks = 1200, batch = "ai")
    public static void chatFallsBackAndUsesTools(GameTestHelper h) throws Exception {
        List<String> asked = new CopyOnWriteArrayList<>(), said = new CopyOnWriteArrayList<>();
        var replies = new ArrayDeque<>(List.of(
                "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"run_commands\",\"arguments\":\"{\\\"commands\\\":[\\\"time set 6000\\\"]}\"}}]},\"finish_reason\":\"tool_calls\"}]}",
                "{\"choices\":[{\"delta\":{\"content\":\"It is noon now.\"},\"finish_reason\":\"stop\"}]}"));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            asked.add(new String(x.getRequestBody().readAllBytes()));
            byte[] b = ("data: " + replies.poll() + "\n\ndata: [DONE]\n\n").getBytes();
            x.sendResponseHeaders(200, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
        VibeCraft.service().config.aiControl = true;
        var all = VibeCraft.connections();
        all.save(connection("gametest-down", 1), null);
        all.save(connection("gametest-up", server.getAddress().getPort()), null);
        all.use("gametest-down");
        all.change(d -> d.fallbacks.add("gametest-up"));

        var out = new net.minecraft.commands.CommandSource() {
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component m) { said.add(m.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        };
        var mc = h.getLevel().getServer();
        mc.getCommands().performPrefixedCommand(mc.createCommandSourceStack().withSource(out).withLevel(h.getLevel()), "vibe \"Make it noon\"");
        h.succeedWhen(() -> {
            h.assertTrue(said.stream().anyMatch(m -> m.contains("It is noon now.")) && VibeCraft.service().current() == null, "waiting for the answer: " + said);
            h.assertTrue(said.stream().anyMatch(m -> m.contains("Continuing with gametest-up")), "the player must be told about the switch: " + said);
            h.assertTrue(asked.size() == 2 && asked.get(1).contains("c1") && asked.get(1).contains("Set the time"), "the tool must really have run: " + asked.getLast());
            server.stop(0);
            try { all.remove("gametest-down"); all.remove("gametest-up"); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        });
    }
}
