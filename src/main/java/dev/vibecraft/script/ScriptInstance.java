package dev.vibecraft.script;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vibecraft.action.Action;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.runtime.ActionResult;
import dev.vibecraft.runtime.GameEvents;
import dev.vibecraft.runtime.Source;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * A running script with a thread of its own. Events and timers wait in a short queue, so a slow script misses events instead
 * of slowing down the game or other scripts.
 */
final class ScriptInstance {
    private static final int QUEUE = 128, MAX_HANDLERS = 64, MAX_CALLS = 500, MAX_STORE = 64 * 1024, GIVE_UP_AFTER = 20;

    private static final class Timer { int every; long due; boolean repeat; volatile boolean queued; }

    private final ScriptManager manager;
    private final String id;
    private final ScriptManager.Meta meta;
    private final ThreadPoolExecutor thread;
    private final Map<Integer, Runnable> listeners = new ConcurrentHashMap<>();
    private final Map<Integer, Timer> timers = new ConcurrentHashMap<>();
    private final Map<Integer, String> actions = new ConcurrentHashMap<>();
    private final ArrayDeque<String> log = new ArrayDeque<>();
    private final CompletableFuture<JsonElement> started = new CompletableFuture<>();
    private Sandbox sandbox;
    /** What the script does right now happens in the name of this task. Script thread, but cancelled from elsewhere. */
    private volatile AgentTask task;
    private volatile boolean stopped, dirty;
    private volatile int runs, failures, missed, inARow;
    private volatile String lastError = "";
    private int calls;
    private volatile long now;

    ScriptInstance(ScriptManager manager, String id, ScriptManager.Meta meta) {
        this.manager = manager;
        this.id = id;
        this.meta = meta;
        thread = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(QUEUE), Thread.ofPlatform().daemon().name("VibeCraft script " + id).stackSize(4 << 20).priority(Thread.MIN_PRIORITY).factory());
    }

    private AgentTask task(ServerLevel level, BlockPos at, UUID player) {
        AgentTask t = manager.service.backgroundTask(level, at, player, Source.SCRIPT, id);
        t.allowed = meta.permissions.stream().map(Permission::byKey).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        t.allowed.add(Permission.READ);
        t.granted.addAll(t.allowed); // approving the script approved these; "deny" still counts
        return t;
    }

    private ServerLevel home() {
        ServerLevel l = manager.service.server().getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(meta.dimension)));
        return l == null ? manager.service.server().overworld() : l;
    }

    private AgentTask homeTask() { return task(home(), new BlockPos(meta.origin[0], meta.origin[1], meta.origin[2]), meta.owner); }

    void start(String source, JsonObject input) {
        thread.execute(() -> {
            try {
                task = homeTask();
                JsonObject store = meta.store.deepCopy(); // others may be reading the old one
                store.add("input", input);
                meta.store = store;
                sandbox = new Sandbox(id, this::host);
                if (stopped) sandbox.stopped = true;
                started.complete(sandbox.start(source, manager.service.config.scriptStartMs));
            } catch (Sandbox.ScriptError e) { fail(e.getMessage()); started.completeExceptionally(e); }
            catch (Throwable e) { VibeCraft.LOGGER.error("Script {} failed to start", id, e); started.completeExceptionally(e); }
        });
    }

    /** Waits for the first run. On an error everything it had registered is taken back. */
    JsonObject await(AgentTask caller) throws InterruptedException {
        while (true) try {
            JsonElement result = started.get(200, TimeUnit.MILLISECONDS);
            JsonObject o = Json.object("result", result, "log", log());
            state().entrySet().forEach(e -> o.add(e.getKey(), e.getValue()));
            return o;
        } catch (java.util.concurrent.TimeoutException e) {
            if (caller.isCancelled() || stopped) { manager.stop(id); throw new InterruptedException(); }
        } catch (java.util.concurrent.ExecutionException e) {
            manager.stop(id);
            throw new ToolException("script_error", (e.getCause() instanceof Sandbox.ScriptError s ? s.getMessage() : "Internal error: " + e.getCause().getClass().getSimpleName()) + (log.isEmpty() ? "" : "\nLog: " + log()));
        }
    }

    boolean isListening() { return !stopped && !(listeners.isEmpty() && timers.isEmpty() && actions.isEmpty()); }

    void stop() {
        stopped = true;
        Sandbox s = sandbox;
        if (s != null) s.stopped = true;
        AgentTask t = task;
        if (t != null) t.cancel();
        listeners.values().forEach(Runnable::run);
        listeners.clear();
        timers.clear();
        actions.values().forEach(manager.actions::remove);
        actions.clear();
        thread.shutdownNow();
        if (dirty) { dirty = false; manager.save(id, meta); }
    }

    /** Server thread. */
    void tick() {
        now++;
        timers.forEach((k, t) -> {
            if (t.queued || now < t.due) return;
            t.due = now + t.every;
            t.queued = true;
            if (!t.repeat) timers.remove(k);
            if (!enqueue(() -> { try { handle(k, homeTask(), "{}"); } finally { t.queued = false; } })) t.queued = false;
        });
        if (dirty && now % 200 == 0) { dirty = false; manager.save(id, meta); }
    }

    private boolean enqueue(Runnable r) {
        try { thread.execute(r); return true; }
        catch (RejectedExecutionException e) { missed++; return false; }
    }

    /** Script thread. */
    private void handle(int handler, AgentTask t, String json) {
        if (stopped) return;
        task = t;
        calls = 0;
        runs++;
        try {
            sandbox.call(handler, json, manager.service.config.scriptEventMs);
            inARow = 0;
        } catch (Sandbox.ScriptError e) {
            if (stopped) return;
            fail(e.getMessage());
            if (++inARow >= GIVE_UP_AFTER) {
                t.say("The script " + id + " was stopped after " + GIVE_UP_AFTER + " errors in a row. The last one: " + e.getMessage().lines().findFirst().orElse(""));
                manager.stop(id);
            }
        }
    }

    private void fail(String message) { failures++; lastError = message; log("ERROR " + message); }

    private void log(String line) { synchronized (log) { log.add(line.length() > 1000 ? line.substring(0, 1000) + "..." : line); if (log.size() > 100) log.removeFirst(); } }

    JsonArray log() { synchronized (log) { return Json.strings(List.copyOf(log)); } }

    JsonObject state() {
        return Json.object("listeners", listeners.size(), "timers", timers.size(), "actions", actions.isEmpty() ? null : Json.strings(actions.values()), "runs", runs, "failures", failures == 0 ? null : failures, "missed_events", missed == 0 ? null : missed, "last_error", lastError.isEmpty() ? null : lastError);
    }

    /** Everything a script can ask for. Answers {"value": ...} or {"error": {code, message}}. */
    private String host(String kind, String json) {
        JsonObject answer = new JsonObject();
        try {
            if (json.length() > Sandbox.MAX_JSON) throw new ToolException("too_large", "Too much data at once.");
            answer.add("value", host(kind, JsonParser.parseString(json)));
        } catch (ToolException e) { answer = ActionResult.error(e.code(), e.getMessage()).json().getAsJsonObject(); }
        catch (RuntimeException e) { answer = ActionResult.error("bad_input", "Wrong arguments for vibe." + kind + ".").json().getAsJsonObject(); }
        return answer.toString();
    }

    private JsonElement host(String kind, JsonElement x) {
        switch (kind) {
            case "call" -> {
                if (++calls > MAX_CALLS) throw new ToolException("rate_limited", "At most " + MAX_CALLS + " actions in one run. Use larger steps, or continue in vibe.after.");
                ActionResult r = manager.service.engine.execute(task, x.getAsJsonObject().get("action").getAsString(), x.getAsJsonObject().getAsJsonObject("args"));
                if (!r.ok()) throw new ToolException(r.code(), r.message());
                return r.data();
            }
            case "on" -> {
                room();
                JsonObject o = x.getAsJsonObject(), filter = o.getAsJsonObject("filter");
                int handler = o.get("id").getAsInt();
                Runnable off = GameEvents.on(o.get("event").getAsString(), h -> {
                    if (!GameEvents.matches(filter, h.data())) return;
                    AgentTask t = task(h.level(), h.pos(), h.player() == null ? meta.owner : h.player().getUUID());
                    enqueue(() -> handle(handler, t, h.data().toString()));
                });
                listeners.put(handler, off);
                if (stopped) off.run();
            }
            case "timer" -> {
                room();
                JsonObject o = x.getAsJsonObject();
                Timer t = new Timer();
                t.every = Math.clamp(o.get("ticks").getAsInt(), 1, 1_728_000);
                t.repeat = o.get("repeat").getAsBoolean();
                t.due = now + t.every;
                timers.put(o.get("id").getAsInt(), t);
            }
            case "off" -> {
                int handler = x.getAsJsonObject().get("id").getAsInt();
                Runnable off = listeners.remove(handler);
                if (off != null) off.run();
                timers.remove(handler);
            }
            case "action" -> { room(); define(x.getAsJsonObject()); }
            case "log" -> log(x.getAsString());
            case "say" -> { String s = x.getAsString(); task.say(s.length() > 1000 ? s.substring(0, 1000) + "..." : s); }
            case "get" -> { JsonElement v = meta.store.get(x.getAsString()); return v == null ? JsonNull.INSTANCE : v; }
            case "set" -> {
                JsonObject o = x.getAsJsonObject(), changed = meta.store.deepCopy();
                changed.add(o.get("key").getAsString(), o.get("value"));
                if (changed.toString().length() > MAX_STORE) throw new ToolException("too_large", "A script can store at most " + MAX_STORE / 1024 + " KB.");
                meta.store = changed;
                dirty = true;
            }
            default -> throw new ToolException("bad_input", "Unknown request " + kind);
        }
        return JsonNull.INSTANCE;
    }

    private void room() { if (listeners.size() + timers.size() + actions.size() >= MAX_HANDLERS) throw new ToolException("At most " + MAX_HANDLERS + " listeners, timers and actions per script."); }

    /** A new action for the AI, carried out by the script. */
    private void define(JsonObject o) {
        int handler = o.get("id").getAsInt();
        String name = o.get("name").getAsString();
        Schema schema = Schema.object();
        for (var e : o.getAsJsonObject("inputs").entrySet()) {
            String type = e.getValue().getAsString();
            boolean optional = type.endsWith("?");
            JsonObject s = switch (optional ? type.substring(0, type.length() - 1) : type) {
                case "string" -> Schema.string(); case "integer" -> Schema.integer(); case "number" -> Schema.number(-1e9, 1e9); case "boolean" -> Schema.bool(); case "position" -> Schema.pos();
                default -> throw new ToolException("bad_input", "Inputs are string, integer, number, boolean or position, with ? when optional; not " + type + ".");
            };
            if (optional) schema.opt(e.getKey(), s, ""); else schema.req(e.getKey(), s, "");
        }
        try {
            // Not for other scripts: two that wait for each other would never finish.
            manager.actions.in("script_" + id, Permission.SCRIPTS).add(name, o.get("description").getAsString(), schema, (t, a) -> invoke(handler, t, a), Action.Trait.CONVERSATION);
        } catch (IllegalStateException e) { throw new ToolException("bad_input", e.getMessage()); }
        actions.put(handler, name);
        if (stopped) manager.actions.remove(name);
    }

    private JsonElement invoke(int handler, AgentTask caller, JsonObject args) throws InterruptedException {
        CompletableFuture<JsonElement> result = new CompletableFuture<>();
        AgentTask t = task(caller.level, caller.origin, caller.playerId);
        if (!enqueue(() -> {
            task = t;
            calls = 0;
            runs++;
            try { result.complete(sandbox.call(handler, args.toString(), manager.service.config.scriptEventMs)); }
            catch (Sandbox.ScriptError e) { fail(e.getMessage()); result.completeExceptionally(e); }
        })) throw new ToolException("The script " + id + " is stopped or too busy.");
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(caller.config.actionTimeoutSeconds);
        while (true) try { return result.get(200, TimeUnit.MILLISECONDS); }
        catch (java.util.concurrent.TimeoutException e) {
            if (caller.isCancelled() || stopped) { t.cancel(); throw new InterruptedException(); }
            if (System.nanoTime() > giveUp) { t.cancel(); throw new ToolException("timeout", "The script did not finish in time."); }
        } catch (java.util.concurrent.ExecutionException e) { throw new ToolException("script_error", e.getCause().getMessage()); }
    }
}
