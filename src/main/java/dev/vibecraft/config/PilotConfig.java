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
        return c;
    }

    public void save() throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(this));
    }
}
