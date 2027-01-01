package dev.vibecraft.script;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.config.SafeFiles;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.runtime.Approvals;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The scripts of one world: files, approval, starting and stopping. Each is a pair in {@code <world>/vibecraft/scripts}:
 * id.js, which people may edit, and id.json with what it may do. Changing either needs a new approval.
 */
public final class ScriptManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_SOURCE = 64 * 1024;
    private static final String ID = "[a-z0-9_]{1,40}";

    static final class Meta {
        String description = "", dimension = "minecraft:overworld";
        Set<String> permissions = new TreeSet<>();
        int[] origin = {0, 0, 0};
        UUID owner;
        /** Start again with the world, because it had something to wait for when it last ran. */
        boolean autostart;
        JsonObject store = new JsonObject();

        /** For a file from a world that may come from anywhere. @return false when it cannot be used */
        boolean repair() {
            if (dimension == null || ResourceLocation.tryParse(dimension) == null || origin == null || origin.length != 3) return false;
            if (description == null) description = "";
            if (permissions == null) permissions = new TreeSet<>();
            permissions.removeIf(k -> Permission.byKey(k) == null);
            return true;
        }
    }

    final PilotService service;
    private final Path dir;
    private final Approvals approvals;
    private final Map<String, Meta> all = new TreeMap<>();
    private final Map<String, ScriptInstance> running = new TreeMap<>();
    ActionRegistry actions;

    public ScriptManager(PilotService service, Path dir, Approvals approvals) {
        this.service = service;
        this.dir = dir;
        this.approvals = approvals;
        if (!Files.isDirectory(dir)) return;
        try (var files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String id = f.getFileName().toString().replaceFirst("\\.json$", "");
                if (!id.matches(ID) || !Files.isRegularFile(file(id))) continue;
                try {
                    Meta m = GSON.fromJson(Files.readString(f), Meta.class);
                    if (m != null && m.repair()) all.put(id, m);
                    else VibeCraft.LOGGER.warn("Ignoring the damaged script {}", f);
                } catch (IOException | RuntimeException e) { VibeCraft.LOGGER.warn("Ignoring the damaged script {}", f, e); }
            }
        } catch (IOException e) { VibeCraft.LOGGER.error("The scripts of this world could not be read", e); }
    }

    private Path file(String id) { return dir.resolve(id + ".js"); }

    synchronized void save(String id, Meta m) {
        try { SafeFiles.write(dir.resolve(id + ".json"), GSON.toJson(m)); }
        catch (IOException e) { VibeCraft.LOGGER.error("The script {} could not be saved", id, e); }
    }

    private String source(String id) {
        try {
            if (Files.size(file(id)) > MAX_SOURCE * 4L) throw new ToolException("too_large", "The script is too large.");
            return Files.readString(file(id));
        } catch (IOException e) { throw new ToolException("The script " + id + " could not be read."); }
    }

    private static String hash(Meta m, String source) { return Approvals.hash("script\n" + String.join(",", m.permissions) + "\n" + source); }

    private Meta require(String id) {
        Meta m = all.get(id);
        if (m == null) throw new ToolException("There is no script " + id + ". Available: " + all.keySet());
        return m;
    }

    public synchronized int size() { return all.size(); }

    /** Server thread. Starts what was running when the world was last closed, as far as it is approved here. */
    public synchronized void start() {
        all.forEach((id, m) -> {
            if (!m.autostart) return;
            try {
                String source = source(id);
                if (approvals.has(hash(m, source))) launch(id, m, source, new JsonObject());
                else VibeCraft.LOGGER.info("The script {} of this world is new or changed: /vibe behaviors approve {}", id, id);
            } catch (ToolException e) { VibeCraft.LOGGER.warn("Script {}: {}", id, e.getMessage()); }
        });
    }

    public synchronized void stopAll() {
        running.values().forEach(ScriptInstance::stop);
        running.clear();
    }

    public void tick() {
        List<ScriptInstance> now;
        synchronized (this) { if (running.isEmpty()) return; now = List.copyOf(running.values()); }
        now.forEach(ScriptInstance::tick);
    }

    private ScriptInstance launch(String id, Meta m, String source, JsonObject input) {
        ScriptInstance old = running.remove(id);
        if (old != null) old.stop();
        ScriptInstance s = new ScriptInstance(this, id, m);
        running.put(id, s);
        s.start(source, input);
        return s;
    }

    private JsonObject run(AgentTask t, String id, JsonObject input) throws InterruptedException, IOException {
        Meta m;
        String source;
        synchronized (this) { m = require(id); }
        source = source(id);
        String hash = hash(m, source);
        if (!approvals.has(hash)) {
            if (t.config.confirmScripts && !t.confirmed("VibeCraft wants to run the script \"" + id + "\": " + m.description + " It may: " + m.permissions.stream().map(k -> Permission.byKey(k).meaning).collect(Collectors.joining("; ")) + ". Its source is in " + dir.getParent().getParent().getFileName() + "/vibecraft/scripts/" + id + ".js. Allow it? Answer yes or no."))
                throw new ToolException("permission_denied", "The player did not allow this script. Stop, or ask what they would like instead.");
            approvals.add(hash);
        }
        ScriptInstance s;
        synchronized (this) {
            if (!service.config.aiControl) throw new ToolException("ai_control_off", "AI control was turned off.");
            s = launch(id, m, source, input);
        }
        JsonObject result = s.await(t);
        synchronized (this) {
            m.autostart = s.isListening();
            if (!m.autostart) { s.stop(); running.remove(id, s); }
            save(id, m);
        }
        result.addProperty("keeps_running", m.autostart);
        return result;
    }

    /** By the player, who thereby approves it. @return false when there is none */
    public synchronized boolean approve(String id) throws IOException {
        Meta m = all.get(id);
        if (m == null) return false;
        String source = source(id);
        approvals.add(hash(m, source));
        m.autostart = true;
        save(id, m);
        if (service.config.aiControl) launch(id, m, source, new JsonObject());
        return true;
    }

    /** @return false when it is not running */
    public synchronized boolean stop(String id) {
        ScriptInstance s = running.remove(id);
        if (s == null) return false;
        s.stop();
        Meta m = all.get(id);
        m.autostart = false;
        save(id, m);
        return true;
    }

    /** @return false when there is none */
    public synchronized boolean remove(String id) {
        if (!all.containsKey(id)) return false;
        stop(id);
        all.remove(id);
        try { Files.deleteIfExists(file(id)); Files.deleteIfExists(dir.resolve(id + ".json")); }
        catch (IOException e) { VibeCraft.LOGGER.error("The script {} could not be deleted", id, e); }
        return true;
    }

    public synchronized JsonArray list() {
        JsonArray out = new JsonArray();
        all.forEach((id, m) -> {
            ScriptInstance s = running.get(id);
            JsonObject o = Json.object("id", id, "kind", "script", "description", m.description, "active", s != null, "permissions", Json.strings(m.permissions));
            if (s != null) s.state().entrySet().forEach(e -> o.add(e.getKey(), e.getValue()));
            out.add(o);
        });
        return out;
    }

    public void register(ActionRegistry actions) {
        this.actions = actions;
        ActionRegistry.Group scripts = actions.in("script", Permission.SCRIPTS);
        List<String> may = Permission.keys().stream().filter(k -> !k.equals("scripts") && !k.equals("automation") && !k.equals("mechanics")).toList();
        scripts.add("write_script", "Saves a JavaScript that adds behavior to this world, and checks its syntax. Load the skill \"scripting\" first: it documents the API. An existing script with this id is replaced. Nothing runs yet; call run_script next.",
                Schema.object().req("id", Schema.string(), "a-z, 0-9, _").req("description", Schema.string(), "One sentence for the player: what it does").req("permissions", Schema.array(Schema.oneOf(may.toArray(String[]::new)), may.size()), "Only what it needs; the player sees this list")
                        .req("source", Schema.string(), "At most 64 KB"), (t, a) -> {
                    String id = a.get("id").getAsString(), source = a.get("source").getAsString();
                    if (!id.matches(ID)) throw new ToolException("bad_input", "Ids are a-z, 0-9 and _, at most 40.");
                    if (source.length() > MAX_SOURCE) throw new ToolException("too_large", "At most 64 KB.");
                    try { Sandbox.check(id, source); } catch (Sandbox.ScriptError e) { throw new ToolException("script_error", e.getMessage()); }
                    int others = service.automations.list().size(); // before our own lock: automations ask for our size while holding theirs
                    synchronized (this) {
                        if (!all.containsKey(id) && all.size() + others >= t.config.maxBehaviors) throw new ToolException("There are already " + t.config.maxBehaviors + " behaviors in this world. Remove one first.");
                        Meta m = all.getOrDefault(id, new Meta());
                        m.description = a.get("description").getAsString();
                        m.permissions = a.getAsJsonArray("permissions").asList().stream().map(JsonElement::getAsString).collect(Collectors.toCollection(TreeSet::new));
                        m.dimension = t.level.dimension().location().toString();
                        m.origin = new int[]{t.origin.getX(), t.origin.getY(), t.origin.getZ()};
                        m.owner = t.playerId;
                        SafeFiles.write(file(id), source);
                        all.put(id, m);
                        save(id, m);
                    }
                    return Json.object("saved", id, "lines", source.lines().count());
                }, Trait.CONVERSATION).returns("{saved, lines}, or the line of the syntax error");
        scripts.add("run_script", "Starts a script, or reloads it when it is running: its listeners, timers and actions are replaced. The player is asked once for every new or changed version. It keeps running if it registered anything to wait for, also after a restart of the world.",
                Schema.object().req("id", Schema.string(), "").opt("input", Schema.any(), "Available to the script as vibe.store.get(\"input\")"), (t, a) -> run(t, a.get("id").getAsString(), a.has("input") ? a.getAsJsonObject("input") : new JsonObject()), Trait.CONVERSATION, Trait.NO_TIMEOUT)
                .returns("{result: value of the last expression, log, keeps_running, listeners, timers, actions}, or the error with its line");
        scripts.add("inspect_script", "Source, log and state of a script, for finding mistakes.", Schema.object().req("id", Schema.string(), ""), (t, a) -> {
            String id = a.get("id").getAsString();
            synchronized (this) {
                Meta m = require(id);
                ScriptInstance s = running.get(id);
                JsonObject o = Json.object("id", id, "description", m.description, "permissions", Json.strings(m.permissions), "active", s != null, "source", source(id), "stored", m.store);
                if (s != null) { s.state().entrySet().forEach(e -> o.add(e.getKey(), e.getValue())); o.add("log", s.log()); }
                return o;
            }
        }, Trait.CONVERSATION);
        scripts.add("stop_script", "Stops a script and keeps its file. remove_behavior deletes it.", Schema.object().req("id", Schema.string(), ""), (t, a) -> {
            if (!stop(a.get("id").getAsString())) throw new ToolException("The script " + a.get("id") + " is not running.");
            return Json.object("stopped", a.get("id"));
        }, Trait.CONVERSATION);
    }
}
