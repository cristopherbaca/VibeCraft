package dev.vibecraft.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.vibecraft.action.Action;
import dev.vibecraft.action.Permission;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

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
    public Map<String, String> permissions = new TreeMap<>();
    /** The same for single actions, e.g. "run_commands": "ask". Counts before the permission. */
    public Map<String, String> actions = new TreeMap<>();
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

    private static final int LIMITS_VERSION = 2;
    /** Which defaults this file was written with; 0 in files from before version 1.1. */
    public int limitsVersion;

    private transient Path file;

    /** Explicit nulls and impossible numbers in a file written by hand. */
    private void repair() {
        PilotConfig d = new PilotConfig();
        if (provider == null) provider = d.provider;
        if (model == null) model = d.model;
        if (effort == null) effort = d.effort;
        if (buildSpeed == null) buildSpeed = d.buildSpeed;
        if (permissions == null) permissions = d.permissions;
        if (actions == null) actions = d.actions;
        maxRadius = Math.clamp(maxRadius, 16, 1024);
        blocksPerTick = Math.clamp(blocksPerTick, 1, 20_000);
        maxBlocksPerCall = Math.clamp(maxBlocksPerCall, 1, 1_000_000);
        permissionLevel = Math.clamp(permissionLevel, 2, 4);
        maxActionsPerMinute = Math.clamp(maxActionsPerMinute, 1, 100_000);
        actionTimeoutSeconds = Math.clamp(actionTimeoutSeconds, 5, 3_600);
        maxBehaviors = Math.clamp(maxBehaviors, 0, 1_000);
        scriptStartMs = Math.clamp(scriptStartMs, 50, 60_000);
        scriptEventMs = Math.clamp(scriptEventMs, 10, 10_000);
        maxBlocksPerEvent = Math.clamp(maxBlocksPerEvent, 0, 100_000);
    }

    /** Raises the limits of earlier versions, where the player never changed them. */
    private void raiseOldLimits() {
        PilotConfig d = new PilotConfig();
        if (maxTurns == 150) maxTurns = d.maxTurns;
        if (maxRadius == 256) maxRadius = d.maxRadius;
        if (maxBlocksPerTask == 200_000) maxBlocksPerTask = d.maxBlocksPerTask;
        if (maxBlocksPerCall == 65_536) maxBlocksPerCall = d.maxBlocksPerCall;
        if (blocksPerTick == 2_000) blocksPerTick = d.blocksPerTick;
        limitsVersion = LIMITS_VERSION;
    }

    public static PilotConfig load(Path file) throws IOException {
        PilotConfig c = null;
        if (Files.exists(file)) {
            try { c = GSON.fromJson(Files.readString(file), PilotConfig.class); }
            catch (JsonParseException e) { throw new IOException(file + " is not valid JSON: " + e.getMessage()); }
        }
        if (c == null) c = new PilotConfig();
        c.file = file;
        if (c.limitsVersion < LIMITS_VERSION) c.raiseOldLimits();
        c.repair();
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
    public Permission.Mode mode(Action a) {
        String m = actions.getOrDefault(a.name(), permissions.getOrDefault(a.permission().key(), "allow"));
        return switch (String.valueOf(m).toLowerCase(Locale.ROOT)) {
            case "allow" -> Permission.Mode.ALLOW;
            case "ask" -> Permission.Mode.ASK;
            default -> Permission.Mode.DENY;
        };
    }

    public void save() throws IOException { SafeFiles.write(file, GSON.toJson(this)); }
}
