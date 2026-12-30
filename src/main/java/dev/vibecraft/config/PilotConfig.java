package dev.vibecraft.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/vibecraft/config.json. Never holds credentials. */
public final class PilotConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Only read to take over a setup from before version 3.0. Connections are in connections.json now. */
    public String provider = "";
    public String model = "claude-opus-5-6";
    public String effort = "medium";
    public int maxTurns = 400;
    /** How far from the player the AI may build, in blocks. */
    public int maxRadius = 512;
    public int maxBlocksPerTask = 1_000_000;
    public int maxBlocksPerCall = 262_144;
    /** Upper bound on world changes in one server tick, on top of a 20 ms time budget. */
    public int blocksPerTick = 4_000;
    /** Ask before one step removes more existing blocks than this. 0 turns the question off. */
    public int confirmRemovalAbove = 8_000;
    /** Permission level required on multiplayer servers. The single-player world owner is always allowed. */
    public int permissionLevel = 3;
    public boolean progressMessages = true;
    /** How building looks: "instant", "normal" or "cinematic". */
    public String buildSpeed = "normal";

    /** The AI may act in the world. Off until the owner turns it on; /vibe off turns it off at once. */
    public boolean aiControl;
    /** Permission -> "allow", "ask" or "deny". Missing ones are allowed. Keys: read, build, commands, players, entities, environment, automation, mechanics, scripts, client. */
    public java.util.Map<String, String> permissions = new java.util.TreeMap<>();
    /** The same for single actions, e.g. "run_commands": "ask". Counts before the permission. */
    public java.util.Map<String, String> actions = new java.util.TreeMap<>();
    /** Ask before a new or changed script runs for the first time. */
    public boolean confirmScripts = true;
    public int maxActionsPerMinute = 600;
    public int actionTimeoutSeconds = 300;
    /** Write every action to logs/vibecraft/actions.jsonl. */
    public boolean actionLog = true;
    /** Scripts, automations and rules in one world. */
    public int maxBehaviors = 64;
    /** Computing time of a script, without waiting for the game: when it starts, and for each event. */
    public int scriptStartMs = 5_000, scriptEventMs = 500;
    /** Blocks that one event of a script or automation may change. */
    public int maxBlocksPerEvent = 4_096;

    /** Which defaults this file was written with; 0 in files from before version 1.1. */
    public int limitsVersion;

    private transient Path file;

    public static PilotConfig load(Path file) throws IOException {
        PilotConfig c = null;
        if (Files.exists(file)) {
            try { c = GSON.fromJson(Files.readString(file), PilotConfig.class); }
            catch (JsonParseException e) { throw new IOException(file + " is not valid JSON: " + e.getMessage()); }
        }
        if (c == null) c = new PilotConfig();
        c.file = file;
        if (c.limitsVersion < 2) { // raise limits the player never changed
            PilotConfig d = new PilotConfig();
            if (c.maxTurns == 150) c.maxTurns = d.maxTurns;
            if (c.maxRadius == 256) c.maxRadius = d.maxRadius;
            if (c.maxBlocksPerTask == 200_000) c.maxBlocksPerTask = d.maxBlocksPerTask;
            if (c.maxBlocksPerCall == 65_536) c.maxBlocksPerCall = d.maxBlocksPerCall;
            if (c.blocksPerTick == 2_000) c.blocksPerTick = d.blocksPerTick;
            c.limitsVersion = 2;
        }
        c.maxRadius = Math.clamp(c.maxRadius, 16, 1024);
        c.blocksPerTick = Math.clamp(c.blocksPerTick, 1, 20_000);
        c.maxBlocksPerCall = Math.clamp(c.maxBlocksPerCall, 1, 1_000_000);
        c.permissionLevel = Math.clamp(c.permissionLevel, 2, 4);
        c.maxActionsPerMinute = Math.clamp(c.maxActionsPerMinute, 1, 100_000);
        c.actionTimeoutSeconds = Math.clamp(c.actionTimeoutSeconds, 5, 3_600);
        c.maxBehaviors = Math.clamp(c.maxBehaviors, 0, 1_000);
        c.scriptStartMs = Math.clamp(c.scriptStartMs, 50, 60_000);
        c.scriptEventMs = Math.clamp(c.scriptEventMs, 10, 10_000);
        c.maxBlocksPerEvent = Math.clamp(c.maxBlocksPerEvent, 0, 100_000);
        if (c.permissions == null) c.permissions = new java.util.TreeMap<>();
        if (c.actions == null) c.actions = new java.util.TreeMap<>();
        return c;
    }

    /** Settings for work after an event: the same, with less room. */
    public PilotConfig forEvents() {
        PilotConfig c = GSON.fromJson(GSON.toJson(this), PilotConfig.class);
        c.maxBlocksPerTask = c.maxBlocksPerCall = maxBlocksPerEvent;
        c.buildSpeed = "instant";
        c.confirmRemovalAbove = 0; // the limit above is lower, and nobody could answer
        return c;
    }

    /** A mode that is not allow, ask or deny counts as deny: a typing mistake must not open anything. */
    public dev.vibecraft.action.Permission.Mode mode(dev.vibecraft.action.Action a) {
        String m = actions.getOrDefault(a.name(), permissions.getOrDefault(a.permission().key(), "allow"));
        return switch (String.valueOf(m).toLowerCase(java.util.Locale.ROOT)) { case "allow" -> dev.vibecraft.action.Permission.Mode.ALLOW; case "ask" -> dev.vibecraft.action.Permission.Mode.ASK; default -> dev.vibecraft.action.Permission.Mode.DENY; };
    }

    public void save() throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(this));
    }
}
