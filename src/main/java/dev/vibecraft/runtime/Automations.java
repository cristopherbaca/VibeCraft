package dev.vibecraft.runtime;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.vibecraft.action.Action;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.config.SafeFiles;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Behavior without code that stays in the world: steps that run at a time or after an event, and the rules of {@link Mechanics}. */
public final class Automations {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String ID = "[a-z0-9_]{1,40}";
    private static final int MAX_FACTOR = 100;

    /** What is saved. */
    private static final class Saved {
        String id, description = "", event, dimension;
        JsonObject filter;
        int every, after, cooldown;
        JsonArray steps;
        int[] origin;
        UUID owner;
        // Rules only:
        String mechanic;
        double factor = 1;

        /** Everything that decides what it does. */
        String hash() { return Approvals.hash("automation\n" + new Gson().toJson(this)); }

        /** Null when it cannot be used. */
        static Saved read(JsonElement e) {
            try {
                Saved s = GSON.fromJson(e, Saved.class);
                return s != null && s.usable() ? s : null;
            } catch (JsonParseException | IllegalArgumentException | ClassCastException ex) { return null; }
        }

        private boolean usable() {
            if (id == null || !id.matches(ID)) return false;
            if (mechanic != null) return Mechanics.NAMES.containsKey(mechanic) && factor >= 0 && factor <= MAX_FACTOR;
            return steps != null && steps.asList().stream().allMatch(Saved::isStep) && (event == null || GameEvents.NAMES.containsKey(event))
                    && dimension != null && ResourceLocation.tryParse(dimension) != null && origin != null && origin.length == 3;
        }

        private static boolean isStep(JsonElement e) { return e.isJsonObject() && e.getAsJsonObject().get("action") instanceof JsonPrimitive; }
    }

    private static final class Running {
        final Saved saved;
        Runnable stop = () -> { };
        long due, readyAt;
        volatile int runs, failures;
        volatile String lastError = "";
        volatile boolean queued;
        Running(Saved s) { saved = s; }
    }

    private final PilotService service;
    private final Path file;
    private final Approvals approvals;
    private final Map<String, Saved> all = new LinkedHashMap<>();
    private final Map<String, Running> running = new LinkedHashMap<>();
    private ExecutorService worker;
    private volatile AgentTask working;
    private long now;

    public Automations(PilotService service, Path file, Approvals approvals) {
        this.service = service;
        this.file = file;
        this.approvals = approvals;
        try {
            load();
        } catch (IOException | RuntimeException e) { VibeCraft.LOGGER.error("{} could not be read; its automations are ignored", file, e); }
    }

    /** The file belongs to the world, which may come from anywhere. Damaged entries are left out here, but not lost. */
    private void load() throws IOException {
        if (!Files.exists(file)) return;
        boolean damaged = false;
        try {
            for (JsonElement e : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
                Saved s = Saved.read(e);
                if (s != null) all.put(s.id, s);
                else {
                    damaged = true;
                    VibeCraft.LOGGER.warn("Ignoring a damaged automation in {}: {}", file, e);
                }
            }
        } catch (IOException | RuntimeException e) {
            damaged = true;
            VibeCraft.LOGGER.error("{} is not valid; its automations are ignored", file, e);
        }
        if (damaged) SafeFiles.keepBroken(file);
    }

    public synchronized void start() {
        stop();
        worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("VibeCraft automations").factory()); // each automation waits at most once, see trigger
        for (Saved s : all.values()) if (approvals.has(s.hash())) begin(s); else VibeCraft.LOGGER.info("The automation {} of this world is not approved on this computer: /vibe behaviors approve {}", s.id, s.id);
        rules();
    }

    public synchronized void stop() {
        running.values().forEach(r -> r.stop.run());
        running.clear();
        rules();
        AgentTask t = working;
        if (t != null) t.cancel();
        if (worker != null) worker.shutdownNow();
        worker = null;
    }

    private void rules() {
        List<Mechanics.Rule> rules = new ArrayList<>();
        for (Running r : running.values()) if (r.saved.mechanic != null) rules.add(new Mechanics.Rule(r.saved.id, r.saved.mechanic, r.saved.filter, r.saved.factor));
        Mechanics.active = List.copyOf(rules);
    }

    private void begin(Saved s) {
        Running r = new Running(s);
        r.due = now + (s.after > 0 ? s.after : s.every);
        try {
            if (s.event != null) r.stop = GameEvents.on(s.event, h -> { if (GameEvents.matches(s.filter, h.data())) trigger(r, h.level(), h.pos(), h.player() == null ? s.owner : h.player().getUUID(), h.data()); });
        } catch (ToolException e) { VibeCraft.LOGGER.warn("Automation {}: {}", s.id, e.getMessage()); return; }
        running.put(s.id, r);
    }

    /** Server thread, once per tick. */
    public synchronized void tick() {
        now++;
        for (Running r : List.copyOf(running.values())) {
            Saved s = r.saved;
            if (s.steps == null || s.event != null || now < r.due) continue;
            ServerLevel level = service.server().getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(s.dimension)));
            if (level != null) trigger(r, level, new BlockPos(s.origin[0], s.origin[1], s.origin[2]), s.owner, new JsonObject());
            if (s.every > 0) r.due = now + s.every;
            else { r.stop.run(); running.remove(s.id); all.remove(s.id); saveQuietly(); } // once only
        }
    }

    private synchronized void trigger(Running r, ServerLevel level, BlockPos pos, UUID player, JsonObject data) {
        if (worker == null || now < r.readyAt || r.queued) return;
        r.readyAt = now + r.saved.cooldown;
        r.queued = true; // a slow automation skips events instead of piling them up
        worker.execute(() -> {
            AgentTask t = service.backgroundTask(level, pos, player, Source.AUTOMATION, r.saved.id);
            working = t;
            try {
                t.granted.addAll(List.of(Permission.values())); // was asked when it was created
                JsonObject result = SessionActions.run(service.engine, t, fill(r.saved.steps, data).getAsJsonArray(), false);
                r.runs++;
                if (result.get("failed").getAsInt() > 0) { r.failures++; r.lastError = result.getAsJsonArray("results").asList().getLast().toString(); }
            } catch (InterruptedException e) { /* switched off */ }
            catch (RuntimeException e) { r.failures++; r.lastError = String.valueOf(e.getMessage()); VibeCraft.LOGGER.error("Automation {} failed", r.saved.id, e); }
            finally { working = null; r.queued = false; }
        });
    }

    /** Puts event data into "{player}" and the like. A text that is only "{pos}" becomes the value itself. */
    static JsonElement fill(JsonElement e, JsonObject data) {
        if (e.isJsonArray()) { JsonArray a = new JsonArray(); e.getAsJsonArray().forEach(x -> a.add(fill(x, data))); return a; }
        if (e.isJsonObject()) { JsonObject o = new JsonObject(); e.getAsJsonObject().entrySet().forEach(x -> o.add(x.getKey(), fill(x.getValue(), data))); return o; }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString() || e.getAsString().indexOf('{') < 0) return e;
        String s = e.getAsString();
        for (var f : data.entrySet()) {
            String key = "{" + f.getKey() + "}";
            if (s.equals(key)) return f.getValue();
            // What players typed must not break out of a command's quotes or add selectors.
            if (s.contains(key)) s = s.replace(key, f.getValue().isJsonPrimitive() ? f.getValue().getAsString().replaceAll("[\\p{Cntrl}\"'\\\\@{}\\[\\]]", "") : f.getValue().toString());
        }
        return new JsonPrimitive(s);
    }

    private void saveQuietly() {
        try { SafeFiles.write(file, GSON.toJson(all.values())); }
        catch (IOException e) { VibeCraft.LOGGER.error("Automations could not be saved", e); }
    }

    private synchronized JsonObject add(Saved s) throws IOException {
        if (!s.id.matches(ID)) throw new ToolException("bad_input", "Ids are a-z, 0-9 and _, at most 40.");
        if (!all.containsKey(s.id) && all.size() + service.scripts.size() >= service.config.maxBehaviors) throw new ToolException("There are already " + service.config.maxBehaviors + " behaviors in this world. Remove one first.");
        boolean replaced = drop(s.id);
        all.put(s.id, s);
        approvals.add(s.hash());
        begin(s);
        rules();
        saveQuietly();
        return Json.object("id", s.id, "active", running.containsKey(s.id), "replaced", replaced ? true : null);
    }

    private boolean drop(String id) {
        Running r = running.remove(id);
        if (r != null) r.stop.run();
        return all.remove(id) != null;
    }

    /** @return false when there is none */
    public synchronized boolean remove(String id) {
        if (!drop(id)) return false;
        rules();
        saveQuietly();
        return true;
    }

    /** For a world that came from elsewhere. @return false when there is none */
    public synchronized boolean approve(String id) throws IOException {
        Saved s = all.get(id);
        if (s == null) return false;
        approvals.add(s.hash());
        if (worker != null && !running.containsKey(id)) { begin(s); rules(); }
        return true;
    }

    public synchronized JsonArray list() {
        JsonArray out = new JsonArray();
        for (Saved s : all.values()) {
            Running r = running.get(s.id);
            out.add(Json.object("id", s.id, "kind", s.mechanic != null ? "rule" : "automation", "description", s.description == null ? "" : s.description, "active", r != null, "approved", approvals.has(s.hash()) ? null : false,
                    "when", s.mechanic != null ? s.mechanic + " x " + s.factor : s.event != null ? s.event : s.every > 0 ? "every " + s.every + " ticks" : "once", "filter", s.filter,
                    "runs", r == null || s.mechanic != null ? null : r.runs, "failures", r == null || r.failures == 0 ? null : r.failures, "last_error", r == null || r.lastError.isEmpty() ? null : r.lastError));
        }
        return out;
    }

    public void register(ActionRegistry actions) {
        String events = String.join("; ", GameEvents.NAMES.entrySet().stream().map(e -> e.getKey() + " (" + e.getValue() + ")").toList());
        actions.in("automation", Permission.AUTOMATION).add("create_automation", "Runs steps later, repeatedly or whenever something happens, also after this request and after a restart. Give exactly one of on_event, every_ticks (20 = 1 second) or after_ticks. "
                        + "In the steps, texts may contain {player}, {pos}, {dimension} and the other fields of the event; ~ and @s in run_commands mean the player of the event. Cannot be undone; remove it with remove_behavior. Events: " + events + ".",
                Schema.object().req("id", Schema.string(), "a-z, 0-9, _. An existing one is replaced").req("description", Schema.string(), "One sentence for the player").req("steps", SessionActions.steps(), "")
                        .opt("on_event", Schema.oneOf(GameEvents.NAMES.keySet().toArray(String[]::new)), "").opt("filter", Schema.any(), "Fields of the event that must match, e.g. {\"block\": \"minecraft:diamond_ore\"}")
                        .opt("every_ticks", Schema.integer(5, 1_728_000), "").opt("after_ticks", Schema.integer(1, 1_728_000), "").opt("cooldown_ticks", Schema.integer(0, 1_728_000), "Least time between two runs"), (t, a) -> {
                    Saved s = saved(t, a);
                    if ((a.has("on_event") ? 1 : 0) + (a.has("every_ticks") ? 1 : 0) + (a.has("after_ticks") ? 1 : 0) != 1) throw new ToolException("bad_input", "Give exactly one of on_event, every_ticks and after_ticks.");
                    s.event = Json.str(a, "on_event", null);
                    s.every = Json.num(a, "every_ticks", 0);
                    s.after = Json.num(a, "after_ticks", 0);
                    s.cooldown = Json.num(a, "cooldown_ticks", 0);
                    s.steps = a.getAsJsonArray("steps");
                    if (s.steps.isEmpty()) throw new ToolException("bad_input", "At least one step is needed.");
                    for (JsonElement e : s.steps) check(t, actions, e.getAsJsonObject().get("action").getAsString());
                    return add(s);
                }, Action.Trait.CONVERSATION).returns("{id, active}");
        String mechanics = String.join("; ", Mechanics.NAMES.entrySet().stream().map(e -> e.getKey() + " (" + e.getValue() + ")").toList());
        actions.in("mechanics", Permission.MECHANICS).add("set_mechanic", "Changes a game mechanic permanently by a factor: 0 prevents it, 0.5 halves it, 3 triples it. Applies at once and also after a restart, until removed with remove_behavior. Mechanics and the fields 'match' can use: " + mechanics + ".",
                Schema.object().req("id", Schema.string(), "a-z, 0-9, _. An existing one is replaced").req("description", Schema.string(), "One sentence for the player").req("mechanic", Schema.oneOf(Mechanics.NAMES.keySet().toArray(String[]::new)), "")
                        .req("factor", Schema.number(0, MAX_FACTOR), "").opt("match", Schema.any(), "Only when these fields match, e.g. {\"entity\": \"minecraft:player\", \"attacker\": \"minecraft:zombie\"}"), (t, a) -> {
                    Saved s = saved(t, a);
                    s.mechanic = a.get("mechanic").getAsString();
                    s.factor = a.get("factor").getAsDouble();
                    s.filter = a.has("match") ? a.getAsJsonObject("match") : null;
                    if (s.factor != 0 && Mechanics.NAMES.get(s.mechanic).contains("only a factor of 0")) throw new ToolException("bad_input", s.mechanic + " can only be prevented (factor 0).");
                    return add(s);
                }, Action.Trait.CONVERSATION).returns("{id, active}");
        actions.in("automation", Permission.READ).add("list_behaviors", "Everything that keeps working in this world without you: automations, mechanic rules and scripts, with how often they ran and their last error.", Schema.object(), (t, a) -> {
            JsonArray list = list();
            list.addAll(service.scripts.list());
            return Json.object("behaviors", list);
        }).returns("{behaviors: [{id, kind, description, active, when, runs, failures, last_error}]}");
        actions.in("automation", Permission.AUTOMATION).add("remove_behavior", "Stops and deletes an automation, a mechanic rule or a script.", Schema.object().req("id", Schema.string(), ""), (t, a) -> {
            String id = a.get("id").getAsString();
            if (!remove(id) && !service.scripts.remove(id)) throw new ToolException("There is no behavior " + id + ". See list_behaviors.");
            return Json.object("removed", id);
        }, Action.Trait.CONVERSATION);
    }

    private static Saved saved(AgentTask t, JsonObject a) {
        Saved s = new Saved();
        s.id = a.get("id").getAsString();
        s.description = a.get("description").getAsString();
        s.filter = a.has("filter") ? a.getAsJsonObject("filter") : null;
        s.dimension = t.level.dimension().location().toString();
        s.origin = new int[]{t.origin.getX(), t.origin.getY(), t.origin.getZ()};
        s.owner = t.playerId;
        return s;
    }

    /** Later nobody can be asked, so every permission is settled now. */
    private void check(AgentTask t, ActionRegistry actions, String name) throws InterruptedException {
        Action a = actions.require(name);
        if (a.is(Action.Trait.CONVERSATION)) throw new ToolException("bad_input", name + " cannot be part of an automation.");
        switch (t.config.mode(a)) {
            case DENY -> throw new ToolException("permission_denied", name + " is not allowed here.");
            case ASK -> t.requestPermission(a.permission());
            case ALLOW -> { }
        }
    }
}
