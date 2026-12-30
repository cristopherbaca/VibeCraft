package dev.vibecraft.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vibecraft.action.Action;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;

/** Actions about actions: finding, combining and previewing them, and looking at what happened. */
public final class SessionActions {
    private static final int MAX_STEPS = 64;

    private SessionActions() {}

    /** The steps of run_actions and of automations. */
    static JsonObject steps() {
        return Schema.array(Schema.object().req("action", Schema.string(), "Name of any action").opt("args", Schema.any(), "Its arguments as an object").build(), MAX_STEPS);
    }

    public static void register(ActionRegistry actions, ExecutionEngine engine) {
        ActionRegistry.Group session = actions.in("session", Permission.READ);
        session.add("list_actions", "All actions by module, with the permission each needs. With 'name': everything about one, including its input schema. Also shows actions that scripts have added since this conversation began; run those with run_actions.",
                Schema.object().opt("name", Schema.string(), "").opt("module", Schema.string(), "e.g. world, player, entity"), (t, a) -> {
                    if (a.has("name")) return describe(actions.require(a.get("name").getAsString()), t);
                    JsonObject modules = new JsonObject();
                    for (Action x : actions.all()) {
                        if (a.has("module") && !a.get("module").getAsString().equals(x.module())) continue;
                        if (!modules.has(x.module())) modules.add(x.module(), new JsonArray());
                        modules.getAsJsonArray(x.module()).add(x.name() + " (" + x.permission().key() + ")");
                    }
                    if (modules.isEmpty()) throw new ToolException("There is no module " + a.get("module") + ".");
                    return modules;
                }).returns("modules with their actions, or for one action {id, description, permission, mode, side, traits, input_schema}");
        session.add("run_actions", "Runs several actions in order, each with its own checks. Faster than separate calls when you already know all steps. Stops at the first failure unless told otherwise.",
                Schema.object().req("steps", steps(), "").opt("keep_going", Schema.bool(), "Continue after a failure"), (t, a) -> run(engine, t, a.getAsJsonArray("steps"), Json.flag(a, "keep_going")), Trait.GUARDS_ITSELF, Trait.NO_TIMEOUT, Trait.CONVERSATION)
                .returns("{done, failed, results} in the order of the steps");
        session.add("preview_action", "Dry run of a building action (fill_region, place_blocks_batch, remove_blocks, copy_structure, place_schematic, shape_terrain): checks it completely and counts what it would change, without changing anything.",
                Schema.object().req("action", Schema.string(), "").req("args", Schema.any(), ""), (t, a) -> {
                    Action x = actions.require(a.get("action").getAsString());
                    if (!x.is(Trait.PREVIEW)) throw new ToolException("bad_input", x.name() + " has no preview.");
                    boolean planned = t.planned, before = t.preview;
                    t.planned = t.preview = true;
                    try {
                        ActionResult r = engine.execute(t, x.name(), object(a.get("args")));
                        if (!r.ok()) throw new ToolException(r.code(), r.message());
                        return r.data();
                    } finally { t.planned = planned; t.preview = before; }
                }).returns("{would_change, existing_blocks_lost, blocks_added, from, to}");
        session.add("get_action_history", "The latest actions by you, scripts, automations and outside programs, newest first. Use it to find out why something in the background did not work.",
                Schema.object().opt("limit", Schema.integer(1, 100), "Default 20").opt("only_failures", Schema.bool(), ""), (t, a) -> engine.log.json(Json.num(a, "limit", 20), Json.flag(a, "only_failures")))
                .returns("a list of {id, time, source, by, action, input, outcome, message, ms, blocks}");
    }

    private static JsonObject describe(Action a, AgentTask t) {
        JsonArray traits = new JsonArray();
        for (Trait x : Trait.values()) if (a.is(x)) traits.add(x.name().toLowerCase(java.util.Locale.ROOT));
        return Json.object("id", a.id(), "description", a.description(), "permission", a.permission().key(), "mode", t.config.mode(a).name().toLowerCase(java.util.Locale.ROOT),
                "side", a.side().name().toLowerCase(java.util.Locale.ROOT), "traits", traits, "input_schema", a.schema());
    }

    static JsonObject object(JsonElement e) {
        if (e == null || e.isJsonNull()) return new JsonObject();
        if (!e.isJsonObject()) throw new ToolException("bad_input", "args must be an object.");
        return e.getAsJsonObject();
    }

    static JsonObject run(ExecutionEngine engine, AgentTask t, JsonArray steps, boolean keepGoing) throws InterruptedException {
        JsonArray results = new JsonArray();
        int done = 0, failed = 0;
        for (JsonElement e : steps) {
            JsonObject step = e.getAsJsonObject();
            String name = step.get("action").getAsString();
            if (name.equals("run_actions")) throw new ToolException("bad_input", "run_actions cannot contain itself.");
            ActionResult r = engine.execute(t, name, object(step.get("args")));
            if (t.isCancelled()) throw new InterruptedException();
            results.add(Json.object("action", name, "ok", r.ok(), "result", r.ok() ? r.data() : null, "error", r.ok() ? null : r.json().getAsJsonObject().get("error")));
            if (r.ok()) done++;
            else { failed++; if (!keepGoing) break; }
        }
        return Json.object("done", done, "failed", failed, "not_started", steps.size() - done - failed, "results", results);
    }
}
