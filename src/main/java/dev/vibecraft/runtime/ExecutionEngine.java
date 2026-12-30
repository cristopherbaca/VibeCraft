package dev.vibecraft.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vibecraft.action.Action;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.config.PilotConfig;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The only way to run an action, for the AI in the game, programs outside it, scripts and automations alike. Checks, in this
 * order: AI control, size, rate, existence, permission, arguments, plan. Then it runs the action with a time limit and
 * writes down what happened. Nothing an action throws gets past it.
 *
 * <p>Actions run on the caller's thread. They reach the world through {@link AgentTask#onServer} for short work and
 * {@link dev.vibecraft.world.TickQueue} for long work, so the game never waits for them.
 */
public final class ExecutionEngine {
    private static final int MAX_INPUT = 2 * 1024 * 1024, MAX_DEPTH = 32;

    public final ActionRegistry actions;
    public final AuditLog log;
    private final PilotConfig config;
    private final Map<Source, RateLimiter> limits = new EnumMap<>(Source.class);

    public ExecutionEngine(ActionRegistry actions, PilotConfig config, AuditLog log) {
        this.actions = actions;
        this.config = config;
        this.log = log;
        for (Source s : Source.values()) limits.put(s, new RateLimiter(config.maxActionsPerMinute));
    }

    /** Never throws. Not for the server thread: the action would wait for the thread it blocks. */
    public ActionResult execute(AgentTask task, String name, JsonObject input) {
        long t0 = System.nanoTime();
        int blocks = task.placed;
        ActionResult r;
        try {
            r = task.isCancelled() ? cancelled() : ActionResult.ok(run(task, name, input));
        } catch (ToolException e) {
            r = ActionResult.error(e.code(), e.getMessage());
        } catch (InterruptedException e) {
            r = cancelled();
        } catch (Throwable e) { // also errors: whoever called has to get an answer
            VibeCraft.LOGGER.error("Action {} failed", name, e);
            r = ActionResult.error("internal", "Internal error in " + name + ": " + e.getClass().getSimpleName() + ". Try another way.");
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        log.add(task.source, task.actor, name, input, r, ms, task.placed - blocks);
        VibeCraft.LOGGER.debug("{} {} took {} ms", name, r.code(), ms);
        return r;
    }

    private static ActionResult cancelled() { return ActionResult.error("cancelled", "The player cancelled this request. Stop now."); }

    private JsonElement run(AgentTask task, String name, JsonObject input) throws Exception {
        if (task.level.getServer().isSameThread()) throw new IllegalStateException("Actions must not be started on the server thread");
        checkControl(task.source);
        checkSize(input, 0, new int[1]);
        if (task.source.isAi()) limits.get(task.source).take();
        Action action = actions.require(name);
        checkAccess(task, action);
        Schema.validate(action.schema(), input, "");
        if (action.is(Trait.NEEDS_PLAN) && !task.planned) throw new ToolException("Call submit_plan first.");
        if (action.is(Trait.NO_TIMEOUT)) return action.handler().call(task, input);
        return task.within(config.actionTimeoutSeconds, () -> action.handler().call(task, input));
    }

    public void checkControl(Source s) {
        if (s.isAi() && !config.aiControl) throw new ToolException("ai_control_off", "AI control is turned off. Only the player can turn it on, with /vibe on.");
    }

    private void checkAccess(AgentTask task, Action a) throws InterruptedException {
        if (a.is(Trait.CONVERSATION) && task.source.isUnattended()) throw new ToolException("permission_denied", a.name() + " is not available in scripts and automations.");
        if (task.readOnly && !a.reads() && !a.is(Trait.GUARDS_ITSELF)) throw new ToolException("permission_denied", "This is an inspection. Nothing may be changed.");
        if (task.allowed != null && !task.allowed.contains(a.permission())) throw new ToolException("permission_denied", task.actor + " did not declare the permission \"" + a.permission().key() + "\", which " + a.name() + " needs.");
        if (!task.source.isAi()) return;
        switch (config.mode(a)) {
            case DENY -> throw new ToolException("permission_denied", a.name() + " is not allowed here (" + a.permission().key() + "). The owner decides that in config/vibecraft/config.json.");
            case ASK -> task.requestPermission(a.permission());
            case ALLOW -> { }
        }
    }

    /** Counts characters roughly and refuses nesting that would overflow the stack of code that walks through it. */
    private static void checkSize(JsonElement e, int depth, int[] size) {
        if (depth > MAX_DEPTH) throw new ToolException("too_large", "The arguments are nested too deeply.");
        if (e.isJsonObject()) for (var x : e.getAsJsonObject().entrySet()) { size[0] += x.getKey().length(); checkSize(x.getValue(), depth + 1, size); }
        else if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) checkSize(x, depth + 1, size);
        else size[0] += e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString().length() : 4;
        if (size[0] > MAX_INPUT) throw new ToolException("too_large", "The arguments are larger than " + MAX_INPUT / 1024 / 1024 + " MB. Split them up.");
    }

    /** What the AI is told exists: exactly what it could run, so nothing the owner has denied. */
    public JsonArray definitions(Predicate<Action> only) {
        JsonArray out = new JsonArray();
        for (Action a : actions.all()) if (only.test(a) && config.mode(a) != Permission.Mode.DENY)
            out.add(Json.object("name", a.name(), "description", a.description(), "input_schema", a.schema()));
        return out;
    }
}
