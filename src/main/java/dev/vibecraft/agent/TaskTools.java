package dev.vibecraft.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vibecraft.action.Action;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.ai.ToolRunner;
import dev.vibecraft.runtime.ActionResult;
import dev.vibecraft.runtime.ExecutionEngine;
import dev.vibecraft.tool.Json;

import java.util.Map;
import java.util.function.Predicate;

/** The actions of the game as tools for one task. */
final class TaskTools implements ToolRunner {
    /** What the status line says during a tool. For the others, their name says it well enough. */
    private static final Map<String, String> ACTIVITIES = Map.ofEntries(
            Map.entry("place_blocks_batch", "building"),
            Map.entry("fill_region", "building"),
            Map.entry("copy_structure", "building"),
            Map.entry("place_schematic", "building"),
            Map.entry("remove_blocks", "clearing"),
            Map.entry("submit_plan", "planning"),
            Map.entry("survey_terrain", "looking around"),
            Map.entry("get_player_context", "looking around"),
            Map.entry("inspect_region", "checking the work"),
            Map.entry("get_block_entity", "checking the work"),
            Map.entry("use_item_on_block", "using an item"),
            Map.entry("run_commands", "running commands"),
            Map.entry("find_entities", "looking for creatures"),
            Map.entry("get_player_status", "checking on you"));

    private final ActionRegistry actions;
    private final ExecutionEngine engine;
    private final AgentTask task;
    private final Predicate<Action> only;
    private final JsonArray definitions;

    /** @param task null when only the descriptions are needed */
    TaskTools(ActionRegistry actions, ExecutionEngine engine, AgentTask task, Predicate<Action> only) {
        this.actions = actions;
        this.engine = engine;
        this.task = task;
        this.only = only;
        definitions = engine.definitions(only);
    }

    @Override public JsonArray definitions() { return definitions; }

    @Override public JsonObject annotations(String name) {
        Action a = actions.find(name);
        return a == null ? null : Json.object("title", a.id(), "readOnlyHint", a.reads(), "destructiveHint", a.is(Trait.DESTRUCTIVE), "openWorldHint", false);
    }

    @Override public synchronized Result run(String name, JsonObject input) {
        Action known = actions.find(name);
        if (known != null && !only.test(known)) return new Result("You may only look, not change anything.", true);
        task.activity = ACTIVITIES.getOrDefault(name, name.replace('_', ' '));
        try {
            ActionResult r = engine.execute(task, name, input);
            return new Result(r.json().toString(), !r.ok());
        } finally { task.activity = AgentTask.THINKING; }
    }
}
