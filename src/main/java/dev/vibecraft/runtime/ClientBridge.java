package dev.vibecraft.runtime;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Actions with side CLIENT: the server asks the game of the player who made the request, and waits for its answer. */
public final class ClientBridge {
    private static final int MAX_JSON = 32_000, TIMEOUT_MS = 10_000;

    public record Request(int id, String name, String args) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "client_action"));
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.composite(ByteBufCodecs.INT, Request::id, ByteBufCodecs.STRING_UTF8, Request::name, ByteBufCodecs.stringUtf8(MAX_JSON), Request::args, Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }

    public record Reply(int id, boolean ok, String json) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "client_result"));
        public static final StreamCodec<ByteBuf, Reply> CODEC = StreamCodec.composite(ByteBufCodecs.INT, Reply::id, ByteBufCodecs.BOOL, Reply::ok, ByteBufCodecs.stringUtf8(MAX_JSON), Reply::json, Reply::new);
        @Override public Type<Reply> type() { return TYPE; }
    }

    private record Waiting(UUID player, CompletableFuture<Reply> reply) {}

    private static final Map<Integer, Waiting> WAITING = new ConcurrentHashMap<>();
    private static final SecureRandom RANDOM = new SecureRandom();

    private ClientBridge() {}

    /** Answers count only from the player who was asked. */
    public static void receive(Player from, Reply r) {
        Waiting w = WAITING.get(r.id);
        if (w != null && w.player.equals(from.getUUID())) w.reply.complete(r);
    }

    private static JsonElement ask(AgentTask t, String name, JsonObject args) throws InterruptedException {
        int id = RANDOM.nextInt();
        CompletableFuture<Reply> reply = new CompletableFuture<>();
        t.onServer(() -> {
            ServerPlayer p = t.player();
            if (p == null) throw new ToolException("No player is attached to this request.");
            if (!p.connection.hasChannel(Request.TYPE)) throw new ToolException("The player's game does not support this.");
            WAITING.put(id, new Waiting(p.getUUID(), reply));
            PacketDistributor.sendToPlayer(p, new Request(id, name, args.toString()));
            return null;
        });
        try {
            for (int waited = 0; !reply.isDone(); waited += 20) {
                if (t.isCancelled()) throw new InterruptedException();
                if (waited > TIMEOUT_MS) throw new ToolException("timeout", "The player's game did not answer.");
                Thread.sleep(20);
            }
            Reply r = reply.join();
            JsonElement json;
            try { json = JsonParser.parseString(r.json); } catch (RuntimeException e) { throw new ToolException("The player's game sent an unreadable answer."); }
            if (!r.ok) throw new ToolException(json.isJsonPrimitive() ? json.getAsString() : "The player's game could not do it.");
            return json;
        } finally { WAITING.remove(id); }
    }

    public static void register(ActionRegistry actions) {
        ActionRegistry.Group client = actions.client("client", Permission.CLIENT);
        client.add("get_client_view", "What the player's own game shows: camera, field of view, open screen, frames per second, render distance, language.", Schema.object(), (t, a) -> ask(t, "get_client_view", a))
                .returns("{camera, fov, hud, screen, fps, render_distance, language}");
        client.add("set_client_view", "Changes the player's camera or hides the display, for example to show off a build. Put it back afterwards.",
                Schema.object().opt("camera", Schema.oneOf("first_person", "behind", "front"), "").opt("hud", Schema.bool(), "").opt("fov", Schema.integer(30, 110), ""), (t, a) -> ask(t, "set_client_view", a)).returns("the new view");
        client.add("take_screenshot", "Saves a picture of what the player sees in their screenshots folder. You cannot see the picture yourself.", Schema.object().req("name", Schema.string(), "a-z, 0-9, _ and -"), (t, a) -> {
            if (!a.get("name").getAsString().matches("[a-z0-9_-]{1,40}")) throw new ToolException("bad_input", "Names are a-z, 0-9, _ and -, at most 40.");
            return ask(t, "take_screenshot", a);
        }).returns("{file, width, height}");
    }
}
