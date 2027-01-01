package dev.vibecraft.item;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.vibecraft.config.SafeFiles;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** What the owner of a world or server allows the equipment to do. config/vibecraft/equipment.json, read when a world starts. */
public final class GearPolicy {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile GearPolicy current = new GearPolicy();

    /** Permission level needed to switch abilities. 0: everyone who owns the item. */
    public int abilityPermission = 0;
    /** Permission level for terrain shaping and building with shovel, staff and wand on a server. */
    public int buildPermission = 2;
    /** Permission level for the teleports of the World Navigator. */
    public int teleportPermission = 0;
    /** Whether the sword may eliminate players at all, and who may do it. Off: it hits them like a normal sword. */
    public boolean eliminatePlayers = false;
    public int eliminatePlayersPermission = 2;
    /** Removes creatures that another mod keeps alive after a proper death was refused. Never applies to players. */
    public boolean removeImmortalCreatures = true;
    /** Vibe Mode makes its wearer immune to everything. Off: it takes away nine tenths of the damage instead. */
    public boolean fullImmunity = true;
    /** Explosions of bow, crossbow, gauntlet and staff break blocks. */
    public boolean weaponsBreakBlocks = false;
    /** Most blocks one swing of a tool may take: areas, veins and trees. */
    public int maxBlocksPerUse = 2048;
    public int blocksPerTick = 400;
    /** Tools never touch these. Ids, or tags with #. */
    public List<String> protectedBlocks = List.of("minecraft:bedrock", "minecraft:barrier", "minecraft:end_portal_frame", "minecraft:end_portal", "minecraft:nether_portal", "minecraft:command_block",
            "minecraft:chain_command_block", "minecraft:repeating_command_block", "minecraft:structure_block", "minecraft:jigsaw", "minecraft:spawner", "minecraft:trial_spawner", "minecraft:vault");
    /** Area digging leaves chests and other blocks with contents alone. Breaking one directly still works. */
    public boolean areasSpareContainers = true;

    public static GearPolicy get() { return current; }

    public static void load(Path file) {
        try {
            GearPolicy p = Files.exists(file) ? GSON.fromJson(Files.readString(file), GearPolicy.class) : null;
            if (p == null) { p = new GearPolicy(); SafeFiles.write(file, GSON.toJson(p)); }
            if (p.protectedBlocks == null) p.protectedBlocks = new GearPolicy().protectedBlocks;
            p.maxBlocksPerUse = Math.clamp(p.maxBlocksPerUse, 1, 20_000);
            p.blocksPerTick = Math.clamp(p.blocksPerTick, 1, 4_000);
            current = p;
        } catch (IOException | JsonParseException e) {
            VibeCraft.LOGGER.error("{} could not be read; using the default equipment rules", file, e);
            current = new GearPolicy();
        }
    }

    /** For tests. */
    public static void use(GearPolicy p) { current = p; }

    public boolean isProtected(BlockState state) {
        for (String s : protectedBlocks) {
            if (s.startsWith("#")) { if (state.getTags().anyMatch(t -> t.location().toString().equals(s.substring(1)))) return true; }
            else if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(s)) return true;
        }
        return false;
    }

    /** Whether an area tool may take this block along. */
    public boolean mayTake(Level level, BlockPos pos, BlockState state) {
        return !state.isAir() && state.getDestroySpeed(level, pos) >= 0 && !isProtected(state) && !(areasSpareContainers && level.getBlockEntity(pos) instanceof net.minecraft.world.Container);
    }

    public boolean mayEliminatePlayers(ServerPlayer attacker) { return eliminatePlayers && (attacker.hasPermissions(eliminatePlayersPermission) || attacker.server.isSingleplayerOwner(attacker.getGameProfile())); }
}
