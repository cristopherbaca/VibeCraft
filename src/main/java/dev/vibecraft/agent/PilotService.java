package dev.vibecraft.agent;

import dev.vibecraft.action.Action;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.RegisterActionsEvent;
import dev.vibecraft.ai.AiException;
import dev.vibecraft.ai.ModelRouter;
import dev.vibecraft.ai.ToolRunner;
import dev.vibecraft.config.ConfigDir;
import dev.vibecraft.config.PilotConfig;
import dev.vibecraft.discovery.DiscoveryTools;
import dev.vibecraft.game.EntityActions;
import dev.vibecraft.game.EnvironmentActions;
import dev.vibecraft.game.GameTools;
import dev.vibecraft.game.PlayerActions;
import dev.vibecraft.integration.Integrations;
import dev.vibecraft.integration.ModIntegration;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.runtime.Approvals;
import dev.vibecraft.runtime.AuditLog;
import dev.vibecraft.runtime.Automations;
import dev.vibecraft.runtime.ClientBridge;
import dev.vibecraft.runtime.ExecutionEngine;
import dev.vibecraft.runtime.SessionActions;
import dev.vibecraft.runtime.Source;
import dev.vibecraft.schematic.SchematicTools;
import dev.vibecraft.script.ScriptManager;
import dev.vibecraft.skills.SkillRegistry;
import dev.vibecraft.world.BuildHistory;
import dev.vibecraft.world.TerrainActions;
import dev.vibecraft.world.TickQueue;
import dev.vibecraft.world.WorldTools;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Owns what belongs to one running world: the tools, the one task that may be running, its undo history, and the behaviors. */
public final class PilotService {
    private static final int UNDO_STEPS = 10;
    /** Older steps are forgotten beyond this many blocks, to save memory. The latest is always kept. */
    private static final long UNDO_BLOCKS = 1_500_000;
    /** Ticks between two updates of the picture in the world, and of the status line. */
    private static final int VIEW_TICKS = 2, STATUS_TICKS = 10;

    public final PilotConfig config;
    public final ExecutionEngine engine;
    public final Automations automations;
    public final ScriptManager scripts;
    private final MinecraftServer server;
    private final TickQueue queue;
    private final List<ModIntegration> integrations = Integrations.load();
    private final ActionRegistry actions = new ActionRegistry();
    private final SkillRegistry skills;
    private final RequestRunner requests;
    private final ArrayDeque<BuildHistory> undo = new ArrayDeque<>();
    private int ticks;
    private volatile AgentTask current;
    private volatile boolean undoing;

    public PilotService(MinecraftServer server) throws IOException {
        this.server = server;
        Path dir = ConfigDir.open(FMLPaths.CONFIGDIR.get());
        config = PilotConfig.load(dir.resolve("config.json"));
        queue = new TickQueue(config.blocksPerTick);
        skills = SkillRegistry.load(dir.resolve("skills"), ModList.get()::isLoaded);
        requests = new RequestRunner(this, VibeCraft.connections(), skills);
        engine = new ExecutionEngine(actions, config, new AuditLog(config.actionLog ? FMLPaths.GAMEDIR.get().resolve("logs/vibecraft/actions.jsonl") : null));
        Path world = server.getWorldPath(LevelResource.ROOT).resolve("vibecraft");
        Approvals approvals = new Approvals(dir.resolve("approved.json"));
        automations = new Automations(this, world.resolve("automations.json"), approvals);
        scripts = new ScriptManager(this, world.resolve("scripts"), approvals);
        registerActions();
        if (config.aiControl) startBehaviors();
    }

    private void registerActions() {
        SessionTools.register(actions, skills, config);
        SessionActions.register(actions, engine);
        DiscoveryTools.register(actions, integrations);
        WorldTools.register(actions);
        TerrainActions.register(actions);
        GameTools.register(actions);
        PlayerActions.register(actions);
        EntityActions.register(actions);
        EnvironmentActions.register(actions);
        SchematicTools.register(actions);
        automations.register(actions);
        scripts.register(actions);
        ClientBridge.register(actions);
        integrations.forEach(i -> i.registerActions(actions));
        NeoForge.EVENT_BUS.post(new RegisterActionsEvent(actions));
    }

    private void startBehaviors() {
        automations.start();
        scripts.start();
    }

    /** The main switch. Off stops the running request, all scripts, automations and rules at once, and refuses everything that follows. Server thread. */
    public void setAiControl(boolean on) throws IOException {
        if (config.aiControl == on) return;
        config.aiControl = on;
        if (on) startBehaviors();
        else {
            AgentTask t = current;
            if (t != null && t.source.isAi()) t.cancel();
            scripts.stopAll();
            automations.stop();
        }
        VibeCraft.LOGGER.info("AI control is now {}", on ? "on" : "off");
        config.save();
    }

    /** Runs validated tool calls. Public so tests can exercise tools exactly as the AI does. */
    public ToolRunner runner(AgentTask task) { return runner(task, a -> true); }

    ToolRunner runner(AgentTask task, Predicate<Action> only) { return new TaskTools(actions, engine, task, only); }

    public AgentTask newTask(ServerLevel level, BlockPos origin, Direction facing, boolean readOnly, Consumer<String> chat) {
        return new AgentTask(level, origin, facing, config, queue, readOnly, chat);
    }

    /** For work after an event: nobody is watching, so it gets less room and cannot ask. */
    public AgentTask backgroundTask(ServerLevel level, BlockPos origin, UUID player, Source source, String actor) {
        AgentTask t = new AgentTask(level, origin, Direction.SOUTH, config.forEvents(), queue, false, m -> server.execute(() -> {
            ServerPlayer p = player == null ? null : server.getPlayerList().getPlayer(player);
            if (p != null) p.sendSystemMessage(Component.literal("[VibeCraft] " + m));
        }));
        t.planned = true;
        t.playerId = player;
        t.source = source;
        t.actor = actor;
        return t;
    }

    /** Only one task at a time may change the world for a player. @param busy what to say when there already is one */
    private synchronized void occupy(AgentTask task, String busy) throws AiException {
        if (undoing) throw new AiException("An undo is still running.");
        if (current != null) throw new AiException(busy);
        current = task;
    }

    /** Starts working on a request of the player in the background. */
    public void start(AgentTask task, String prompt) throws AiException {
        ModelRouter.Route route = requests.route(task, prompt);
        occupy(task, "A request is already running. Use /vibe status or /vibe cancel.");
        Thread.ofPlatform().daemon().name("VibeCraft agent").start(() -> {
            try {
                String answer = requests.run(task, prompt, route);
                task.say(answer.isBlank() ? "Finished." : answer);
            } catch (InterruptedException e) {
                task.say("Cancelled. /vibe undo removes what was already built.");
            } catch (AiException e) {
                task.say(e.getMessage());
            } catch (RuntimeException | LinkageError e) {
                VibeCraft.LOGGER.error("Request failed", e);
                task.say("Something went wrong inside VibeCraft. Details are in the game log.");
            } finally { finish(task); }
        });
    }

    public interface ToolWork { void run() throws Exception; }

    /** Runs a large change by a hand-held tool as the current task, so it cannot collide with the AI and can be undone like its work. */
    public void startTool(AgentTask task, ToolWork work) throws AiException {
        occupy(task, "Something is being built already. Wait, or use /vibe cancel.");
        Thread.ofPlatform().daemon().name("VibeCraft tool").start(() -> {
            try { work.run(); }
            catch (InterruptedException e) { /* cancelled */ }
            catch (Exception e) { VibeCraft.LOGGER.error("A tool failed", e); }
            finally { finish(task); }
        });
    }

    /** Makes a session of an outside program the running task until {@link #finish}. */
    public void hold(AgentTask task) throws AiException { occupy(task, "VibeCraft is working on something else. Try again later."); }

    /** Stores the task's changes for undo and frees the slot. */
    public synchronized void finish(AgentTask task) {
        if (!task.history.isEmpty() || task.history.commands() > 0) {
            undo.push(task.history);
            while (undo.size() > UNDO_STEPS || undo.size() > 1 && undo.stream().mapToLong(BuildHistory::size).sum() > UNDO_BLOCKS) undo.removeLast();
        }
        if (current == task) current = null;
        task.status.accept("");
        task.siteMin = task.cursor = null;
        server.execute(() -> { task.releaseSite(); task.view.run(); });
    }

    /** Server thread only. @param done hears how it ended @return what to tell the player until then */
    public synchronized String undo(Consumer<String> done) throws AiException {
        if (current != null) throw new AiException("Cancel the running request first: /vibe cancel");
        if (undoing) throw new AiException("An undo is already running.");
        BuildHistory h = undo.poll();
        if (h == null) return "There is nothing to undo.";
        if (h.isEmpty()) return "The last request only ran commands, and those cannot be undone. Ask me to reverse it, or undo again for the request before it.";
        List<Runnable> jobs;
        try {
            integrations.forEach(i -> i.beforeUndo(h));
            jobs = h.beginUndo();
        } catch (RuntimeException | LinkageError e) {
            undo.push(h);
            VibeCraft.LOGGER.error("Undo failed", e);
            throw new AiException("Undo did not work. Nothing was restored yet; you can try again. Details are in the game log.");
        }
        undoing = true;
        SiteChunks chunks = new SiteChunks();
        chunks.hold(h.level(), h.chunks());
        queue.submit(jobs, () -> false).whenComplete((v, e) -> {
            undoing = false;
            server.execute(chunks::release);
            if (e != null && !(e instanceof CancellationException)) VibeCraft.LOGGER.error("An undo stopped half-way", e);
            done.accept(e == null ? "Undo finished." : "Undo stopped half-way, so some blocks were not restored. Details are in the game log.");
        });
        String doing = h.size() > 0 ? "Restoring " + h.size() + " blocks..." : h.entities() > 0 ? "Removing what was summoned..." : "Undoing...";
        return h.commands() > 0 ? doing + " Other effects of its commands stay." : doing;
    }

    public MinecraftServer server() { return server; }
    public String systemPrompt(AgentTask task) { return SystemPrompt.of(task, skills); }
    public AgentTask current() { return current; }
    public synchronized int undoSteps() { return undo.size(); }
    public SkillRegistry skills() { return skills; }

    /** Server thread, once per tick. */
    public void tick() {
        queue.tick();
        automations.tick();
        scripts.tick();
        AgentTask t = current;
        if (t == null) return;
        ticks++;
        if (ticks % VIEW_TICKS == 0) t.view.run();
        if (ticks % STATUS_TICKS == 0) t.status.accept(status(t));
    }

    /** For example "Building (12s, 340 blocks)". */
    private static String status(AgentTask t) {
        long seconds = (System.nanoTime() - t.startedNanos) / 1_000_000_000;
        int blocks = t.placed + (t.stepTotal > 0 ? t.stepDone : 0);
        return Character.toUpperCase(t.activity.charAt(0)) + t.activity.substring(1) + " (" + seconds + "s" + (blocks > 0 ? ", " + blocks + " blocks)" : ")");
    }

    public void shutdown() {
        AgentTask t = current;
        if (t != null) t.cancel();
        scripts.stopAll();
        automations.stop();
        queue.clear();
        engine.log.close();
    }
}
