package dev.vibebuilding.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/vibebuilding/config.json. Never holds credentials. */
public final class PilotConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** "api" or "claude-code". Empty until /claude setup has been completed. */
    public String provider = "";
    public String model = "claude-opus-5-6";
    public String effort = "medium";
    public int maxTurns = 150;
    /** How far from the player the AI may build, in blocks. */
    public int maxRadius = 256;
    public int maxBlocksPerTask = 200_000;
    public int maxBlocksPerCall = 65_536;
    /** Upper bound on world changes in one server tick, on top of a 20 ms time budget. */
    public int blocksPerTick = 2_000;
    /** Ask before one step removes more existing blocks than this. 0 turns the question off. */
    public int confirmRemovalAbove = 8_000;
    /** Permission level required on multiplayer servers. The single-player world owner is always allowed. */
    public int permissionLevel = 3;
    public boolean progressMessages = true;
    /** How building looks: "instant", "normal" or "cinematic". */
    public String buildSpeed = "normal";

    private transient Path file;

    public static PilotConfig load(Path file) throws IOException {
        PilotConfig c = null;
        if (Files.exists(file)) {
            try { c = GSON.fromJson(Files.readString(file), PilotConfig.class); }
            catch (JsonParseException e) { throw new IOException(file + " is not valid JSON: " + e.getMessage()); }
        }
        if (c == null) c = new PilotConfig();
        c.file = file;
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
