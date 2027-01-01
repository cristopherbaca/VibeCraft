package dev.vibecraft.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.AiException;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.ai.ToolRunner;
import dev.vibecraft.auth.CredentialStore;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.runtime.ActionResult;
import dev.vibecraft.runtime.Source;
import dev.vibecraft.tool.ToolException;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Lets an MCP client outside the game, such as Claude Desktop or an editor, use the same tools as the AI in the game.
 * Off unless the owner turns it on. Only this computer can connect, and only with the access key.
 *
 * <p>The first tool call opens a session, which counts as the running task: it cannot collide with a build, /vibe cancel
 * ends it, and after {@link #IDLE_MS} without calls it closes and /vibe undo takes back what it built.
 */
public final class ExternalMcp implements ToolRunner, AutoCloseable {
    public static final String OFF = "off", READ = "read", BUILD = "build";
    static final String KEY = "external-mcp";
    private static final long IDLE_MS = 45_000;

    private static ExternalMcp running;
    private static String problem = "";

    private final MinecraftServer game;
    private final PilotService service;
    private final boolean readOnly;
    private final McpServer http;
    private volatile AgentTask session;
    private long last;
    private volatile boolean closed;

    /** @param port 0 for any free one */
    public ExternalMcp(MinecraftServer game, PilotService service, boolean readOnly, int port, String key) throws IOException {
        this.game = game;
        this.service = service;
        this.readOnly = readOnly;
        http = new McpServer(this, port, key);
        Thread.ofPlatform().daemon().name("VibeCraft MCP sessions").start(() -> {
            try { while (!closed) { Thread.sleep(1000); endIfIdle(); } } catch (InterruptedException e) { /* closing */ }
        });
    }

    /** Starts, stops or restarts to match the settings. Failing to start never stops the game. */
    public static synchronized void apply(MinecraftServer game, PilotService service, Connections settings) {
        stop();
        problem = "";
        if (game == null || service == null || settings.externalMcp().equals(OFF)) return;
        try {
            running = new ExternalMcp(game, service, settings.externalMcp().equals(READ), settings.externalMcpPort(), key());
            VibeCraft.LOGGER.info("Outside MCP clients may connect to {} ({})", running.http.url(), settings.externalMcp());
        } catch (IOException e) {
            problem = "Port " + settings.externalMcpPort() + ": " + e.getMessage();
            VibeCraft.LOGGER.warn("Outside MCP access could not start. {}", problem);
        }
    }

    public String address() { return http.url(); }

    public static synchronized void stop() { if (running != null) running.close(); running = null; }

    /** Empty when it runs or is off. */
    public static synchronized String problem() { return problem; }
    public static synchronized String url() { return running == null ? "" : running.http.url(); }

    /** The saved access key, or a new one. It is kept where the API keys are, or only for this session if that is not possible. */
    public static synchronized String key() throws IOException {
        String env = System.getenv("VIBECRAFT_MCP_KEY");
        if (env != null && !env.isBlank()) return env.strip();
        String saved = CredentialStore.canSave() ? CredentialStore.saved(KEY) : null;
        if (saved != null && !saved.isBlank()) return saved;
        if (running != null) return running.http.token();
        String made = McpServer.newToken();
        if (CredentialStore.canSave()) CredentialStore.save(KEY, made);
        return made;
    }

    /** What most MCP clients accept as configuration. Contains the key: for the clipboard of the owner, never for the chat or the log. */
    public static synchronized String clientConfig() {
        return running == null ? "" : """
                {"mcpServers": {"vibecraft": {"type": "http", "url": "%s", "headers": {"Authorization": "Bearer %s"}}}}""".formatted(running.http.url(), running.http.token());
    }

    @Override public JsonArray definitions() { return service.runner(null).definitions(); }

    @Override public JsonObject annotations(String name) { return service.runner(null).annotations(name); }

    @Override
    public synchronized Result run(String name, JsonObject input) {
        try { service.engine.checkControl(Source.EXTERNAL); }
        catch (ToolException e) { return new Result(ActionResult.error(e.code(), e.getMessage()).json().toString(), true); }
        AgentTask task;
        try { task = session(); }
        catch (AiException e) { return new Result(e.getMessage(), true); }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result("The game is closing.", true);
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            VibeCraft.LOGGER.warn("A session for an outside MCP client could not start", e);
            return new Result("The game is not ready.", true);
        }
        try { return service.runner(task).run(name, input); }
        finally { last = System.currentTimeMillis(); }
    }

    private AgentTask session() throws AiException, InterruptedException, ExecutionException, TimeoutException {
        if (session != null && !session.isCancelled()) return session;
        end();
        // The owner of the world, or the first administrator online. Without one there is nobody the work could belong to.
        AgentTask task = game.submit(() -> {
            ServerPlayer p = game.getPlayerList().getPlayers().stream().filter(x -> game.isSingleplayerOwner(x.getGameProfile()) || x.hasPermissions(service.config.permissionLevel)).findFirst().orElse(null);
            if (p == null) return null;
            AgentTask t = service.newTask(p.serverLevel(), p.blockPosition(), p.getDirection(), readOnly, m -> game.execute(() -> p.sendSystemMessage(Component.literal(m))));
            t.playerId = p.getUUID();
            t.planned = true;
            t.source = Source.EXTERNAL;
            p.displayClientMessage(Component.translatable("message.vibecraft.mcp_session"), true);
            return t;
        }).get(10, TimeUnit.SECONDS);
        if (task == null) throw new AiException("The owner or an administrator has to be in the world.");
        service.hold(task);
        return session = task;
    }

    private synchronized void endIfIdle() { if (session != null && (session.isCancelled() || System.currentTimeMillis() - last > IDLE_MS)) end(); }

    private void end() {
        if (session == null) return;
        service.finish(session);
        session = null;
    }

    @Override public void close() {
        closed = true;
        http.close();
        // Without the lock: a running call holds it and may be waiting for the very thread that closes this.
        AgentTask s = session;
        session = null;
        if (s != null) { s.cancel(); service.finish(s); }
    }
}
