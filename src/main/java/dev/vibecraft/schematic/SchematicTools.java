package dev.vibecraft.schematic;

import com.google.gson.JsonObject;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.world.Builder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads and writes .nbt files in the "schematics" folder, the format and place Create's Schematic Table uses. */
public final class SchematicTools {
    private static final long MAX_BYTES = 64L * 1024 * 1024;

    private SchematicTools() {}

    public static void register(ActionRegistry actions) {
        ActionRegistry.Group read = actions.in("schematic", Permission.READ);
        read.add("list_schematics", "Schematic files the player has saved.", Schema.object(), (t, a) -> Json.object("schematics", Json.strings(names())));
        read.add("save_schematic", "Saves a box as a Create-compatible schematic. Only when the player asks for one.",
                Schema.object().req("name", Schema.string(), "a-z, 0-9, _ and -").req("from", Schema.pos(), "").req("to", Schema.pos(), ""), SchematicTools::save);
        actions.in("schematic", Permission.BUILD).add("place_schematic", "Builds a saved schematic with its lowest corner at 'at'. Contents and settings of machines are not restored; set them afterwards.",
                Schema.object().req("name", Schema.string(), "").req("at", Schema.pos(), ""), SchematicTools::place, Trait.NEEDS_PLAN, Trait.PREVIEW);
    }

    /** Names only, never paths, so a request cannot reach files elsewhere. */
    static Path file(String name) {
        if (!name.matches("[A-Za-z0-9_-]{1,64}")) throw new ToolException("Schematic names may only use letters, digits, _ and -");
        return folder().resolve(name + ".nbt");
    }

    private static Path folder() { return FMLPaths.GAMEDIR.get().resolve("schematics"); }

    private static List<String> names() throws IOException {
        if (!Files.isDirectory(folder())) return List.of();
        try (var s = Files.list(folder())) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".nbt")).map(n -> n.substring(0, n.length() - 4)).sorted().limit(200).toList();
        }
    }

    private static JsonObject save(AgentTask t, JsonObject a) throws Exception {
        BoundingBox b = Json.box(a);
        if (Json.volume(b) > 500_000) throw new ToolException("Too large; the limit is 500000 blocks");
        BlockPos min = new BlockPos(b.minX(), b.minY(), b.minZ());
        t.checkRead(b);
        Path f = file(a.get("name").getAsString());
        if (Files.exists(f)) throw new ToolException("A schematic with that name exists. Choose another name.");
        CompoundTag tag = t.onServer(() -> {
            StructureTemplate s = new StructureTemplate();
            s.fillFromWorld(t.level, min, b.getLength().offset(1, 1, 1), false, null);
            return s.save(new CompoundTag());
        });
        Files.createDirectories(f.getParent());
        NbtIo.writeCompressed(tag, f);
        return Json.object("saved", "schematics/" + f.getFileName());
    }

    private static JsonObject place(AgentTask t, JsonObject a) throws Exception {
        Path f = file(a.get("name").getAsString());
        if (!Files.isRegularFile(f)) throw new ToolException("No such schematic. Available: " + names());
        CompoundTag tag = NbtIo.readCompressed(f, NbtAccounter.create(MAX_BYTES));
        BlockPos at = Json.pos(a, "at");
        HolderLookup.RegistryLookup<net.minecraft.world.level.block.Block> blocks = t.level.registryAccess().lookupOrThrow(Registries.BLOCK);
        ListTag palette = tag.getList("palette", Tag.TAG_COMPOUND);
        BlockState[] states = new BlockState[palette.size()];
        for (int i = 0; i < states.length; i++) {
            CompoundTag entry = palette.getCompound(i);
            BlockState s = NbtUtils.readBlockState(blocks, entry);
            if (s.isAir() && !entry.getString("Name").endsWith("air")) throw new ToolException("This schematic needs a block that is not installed: " + entry.getString("Name"));
            states[i] = s.isAir() ? s : Builder.parse(Builder.name(s)); // the same block rules as everywhere else
        }
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        for (Tag e : tag.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) e;
            ListTag p = c.getList("pos", Tag.TAG_INT);
            int i = c.getInt("state");
            if (i < 0 || i >= states.length) throw new ToolException("This schematic file is damaged.");
            plan.put(at.offset(p.getInt(0), p.getInt(1), p.getInt(2)), states[i]);
        }
        return Builder.place(t, plan);
    }
}
