package dev.vibecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.GameMasterBlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Looking at the world and changing it. */
public final class WorldTools {
    private static final GameProfile WORKER = new GameProfile(UUID.nameUUIDFromBytes("vibecraft:worker".getBytes(StandardCharsets.UTF_8)), "[VibeCraft]");
    private static final int MAX_READ = 40_000, MAX_COUNT = 8 * MAX_READ, MAX_DATA = 6000;
    private static final String SYMBOLS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789#@%&*+=?!$";
    /** For the kinds that no letter is left for. */
    private static final char OTHERS = '~';

    private WorldTools() {}

    public static void register(ActionRegistry actions) {
        ActionRegistry.Group read = actions.in("world", Permission.READ), build = actions.in("world", Permission.BUILD);
        read.add("get_player_context", "The player's position when they made the request, which way they face, the dimension, and the building limits.",
                Schema.object(), (t, a) -> context(t));
        read.add("survey_terrain", "Ground height map around a point: highest solid Y per sampled column, plus the surface blocks. Use it to choose a site.",
                Schema.object().req("center", Schema.pos(), "y is ignored").req("radius", Schema.integer(1, 256), ""), WorldTools::survey);
        read.add("inspect_region", "Reads the blocks in a box as text layers from bottom to top. Rows go north to south (z), columns west to east (x). '.' is air. Max " + MAX_READ + " blocks, or " + MAX_COUNT + " with summary_only.",
                box().opt("summary_only", Schema.bool(), "Only count blocks"), WorldTools::inspect);
        read.add("get_block_entity", "Saved data of the block entity at a position (inventory, settings, speed...).",
                Schema.object().req("pos", Schema.pos(), ""), WorldTools::blockEntity);
        build.add("place_blocks_batch", "Places individual blocks at absolute coordinates. Block format: namespace:id[prop=value,...]. Later entries win. Use minecraft:air to remove.",
                Schema.object().req("blocks", Schema.array(Schema.object().req("block", Schema.string(), "").req("at", Schema.array(Schema.pos(), 4096), "Positions that all get this block").build(), 512), ""),
                WorldTools::batch, Trait.NEEDS_PLAN, Trait.PREVIEW);
        build.add("fill_region", "Fills a box. Modes: solid; hollow (shell, inside becomes air); walls (4 sides only); frame (12 edges); ellipsoid and cylinder_x/y/z (fitted to the box, solid); "
                        + "ellipsoid_shell and cylinder_x/y/z shells via 'shell'. 'replace' limits it to one existing block id.",
                box().req("block", Schema.string(), "").opt("mode", Schema.oneOf("solid", "hollow", "walls", "frame", "ellipsoid", "cylinder_x", "cylinder_y", "cylinder_z"), "Default solid")
                        .opt("shell", Schema.bool(), "For ellipsoid and cylinder: only the 1-block skin; the inside is left untouched")
                        .opt("replace", Schema.string(), "Block id, e.g. minecraft:air"), WorldTools::fill, Trait.NEEDS_PLAN, Trait.PREVIEW);
        build.add("remove_blocks", "Clears a box to air.", box(), (t, a) -> Builder.place(t, all(Json.box(a), t)), Trait.NEEDS_PLAN, Trait.PREVIEW, Trait.DESTRUCTIVE);
        build.add("copy_structure", "Copies a box so its lowest corner lands at 'to_corner', optionally mirrored and rotated. Great for the second wing or repeated modules. Air is not copied. Settings and inventories are not copied.",
                box().req("to_corner", Schema.pos(), "").opt("mirror", Schema.oneOf("none", "x", "z"), "x flips west/east, z flips north/south; applied before rotation")
                        .opt("rotation", Schema.oneOf("0", "90", "180", "270"), "Clockwise seen from above").opt("move", Schema.bool(), "Also clear the original"), WorldTools::copy, Trait.NEEDS_PLAN, Trait.PREVIEW);
        build.add("use_item_on_block", "Right-clicks a block like a player would, with an item or an empty hand. Needed for everything placement alone cannot do: levers, starting bearings (empty hand), "
                        + "inserting fuel, tires or filters, dyeing, wrenching. Returns the block before and after.",
                Schema.object().req("pos", Schema.pos(), "").opt("item", Schema.string(), "Item id; omit for an empty hand").opt("count", Schema.integer(1, 64), "")
                        .opt("face", Schema.oneOf("up", "down", "north", "south", "east", "west"), "Side that is clicked, default up")
                        .opt("sneak", Schema.bool(), ""), WorldTools::use, Trait.NEEDS_PLAN);
    }

    public static Schema box() { return Schema.object().req("from", Schema.pos(), "One corner [x,y,z]").req("to", Schema.pos(), "Opposite corner, inclusive"); }

    private static JsonElement context(AgentTask t) {
        return Json.object("position", t.origin, "facing", t.facing.getName(), "in_front", t.origin.relative(t.facing, 3), "right_hand_side", t.facing.getClockWise().getName(),
                "dimension", t.level.dimension().location(), "min_y", t.level.getMinBuildHeight(), "max_y", t.level.getMaxBuildHeight() - 1,
                "axes", "+x east, +y up, +z south", "max_distance_from_player", t.config.maxRadius, "max_blocks_per_call", t.config.maxBlocksPerCall,
                "max_blocks_for_request", t.config.maxBlocksPerTask);
    }

    private static JsonElement blockEntity(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos p = Json.pos(a, "pos");
        t.checkRead(p);
        return t.onServer(() -> {
            BlockEntity be = t.level.getBlockEntity(p);
            String data = be == null ? "none" : be.saveWithoutMetadata(t.level.registryAccess()).toString();
            return Json.object("block", Builder.name(t.level.getBlockState(p)), "data", data.length() > MAX_DATA ? data.substring(0, MAX_DATA) + "...(cut)" : data);
        });
    }

    private static JsonElement batch(AgentTask t, JsonObject a) throws InterruptedException {
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        for (JsonElement e : a.getAsJsonArray("blocks")) {
            BlockState s = Builder.parse(e.getAsJsonObject().get("block").getAsString());
            for (JsonElement p : e.getAsJsonObject().getAsJsonArray("at")) plan.put(Json.pos(p), s);
        }
        return Builder.place(t, plan);
    }

    private static JsonElement survey(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos c = Json.pos(a, "center");
        int radius = a.get("radius").getAsInt(), step = Math.max(1, radius / 12);
        t.checkRead(new BoundingBox(c.getX() - radius, c.getY(), c.getZ() - radius, c.getX() + radius, c.getY(), c.getZ() + radius));
        int n = 2 * (radius / step) + 1;
        int[][] h = new int[n][n];
        Map<String, Integer> surface = new LinkedHashMap<>();
        List<Runnable> jobs = new ArrayList<>();
        for (int iz = 0; iz < n; iz++) for (int ix = 0; ix < n; ix++) {
            int fx = ix, fz = iz, x = c.getX() + (ix - n / 2) * step, z = c.getZ() + (iz - n / 2) * step;
            jobs.add(() -> {
                t.level.getChunk(x >> 4, z >> 4);
                int y = t.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                h[fz][fx] = y;
                surface.merge(Builder.name(t.level.getBlockState(new BlockPos(x, y, z))), 1, Integer::sum);
            });
        }
        t.inTicks(jobs);
        JsonArray rows = new JsonArray();
        for (int[] row : h) rows.add(String.join(" ", Arrays.stream(row).mapToObj(Integer::toString).toList()));
        return Json.object("first_column_x", c.getX() - n / 2 * step, "first_row_z", c.getZ() - n / 2 * step, "step", step, "heights", rows, "surface", counts(surface));
    }

    /** Gives every kind of block a letter, in the order they are met, and counts them. */
    private static final class Legend {
        private final Map<String, Character> symbols = new LinkedHashMap<>();
        private final Map<String, Integer> count = new LinkedHashMap<>();

        char symbol(BlockState s) {
            if (s.isAir()) return '.';
            String name = Builder.name(s);
            count.merge(name, 1, Integer::sum);
            return symbols.computeIfAbsent(name, n -> symbols.size() < SYMBOLS.length() ? SYMBOLS.charAt(symbols.size()) : OTHERS);
        }

        boolean isFull() { return symbols.size() > SYMBOLS.length(); }

        JsonObject json() {
            JsonObject o = new JsonObject();
            symbols.forEach((name, c) -> o.addProperty(name, c + " x" + count.get(name)));
            return o;
        }
    }

    private static JsonElement inspect(AgentTask t, JsonObject a) throws InterruptedException {
        BoundingBox b = Json.box(a);
        boolean summary = Json.flag(a, "summary_only");
        if (Json.volume(b) > (summary ? MAX_COUNT : MAX_READ)) throw new ToolException("That box has " + Json.volume(b) + " blocks; the limit is " + MAX_READ + ", or " + MAX_COUNT + " with summary_only");
        t.checkRead(b);
        return t.onServer(() -> {
            Legend legend = new Legend();
            JsonArray layers = new JsonArray();
            for (int y = b.minY(); y <= b.maxY(); y++) {
                JsonArray rows = layer(t, b, y, legend);
                if (rows != null && !summary) layers.add(Json.object("y", y, "rows", rows));
            }
            return Json.object("lowest_corner", new BlockPos(b.minX(), b.minY(), b.minZ()), "blocks", legend.json(), "layers", summary ? null : layers,
                    "note", legend.isFull() ? OTHERS + " stands for several rarer blocks" : null);
        });
    }

    /** @return one text per row, or null when there is only air */
    private static JsonArray layer(AgentTask t, BoundingBox b, int y, Legend legend) {
        JsonArray rows = new JsonArray();
        boolean any = false;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int z = b.minZ(); z <= b.maxZ(); z++) {
            StringBuilder row = new StringBuilder(b.getXSpan());
            for (int x = b.minX(); x <= b.maxX(); x++) {
                BlockState s = t.level.getBlockState(at.set(x, y, z));
                any |= !s.isAir();
                row.append(legend.symbol(s));
            }
            rows.add(row.toString());
        }
        return any ? rows : null;
    }

    private static JsonElement fill(AgentTask t, JsonObject a) throws InterruptedException {
        BoundingBox b = Json.box(a);
        checkVolume(b, t);
        BlockState state = Builder.parse(a.get("block").getAsString());
        String mode = Json.str(a, "mode", "solid");
        Map<BlockPos, BlockState> plan = Shapes.plan(b, mode, Json.flag(a, "shell"), state, Builder.air());
        if (a.has("replace")) {
            var only = Builder.parse(a.get("replace").getAsString()).getBlock();
            plan.keySet().forEach(t::checkBuild);
            List<BlockPos> skip = new ArrayList<>();
            List<Runnable> jobs = new ArrayList<>(plan.size());
            for (BlockPos p : plan.keySet()) jobs.add(() -> { if (!t.level.getBlockState(p).is(only)) skip.add(p); });
            t.inTicks(jobs);
            skip.forEach(plan::remove);
        }
        return Builder.place(t, plan);
    }

    private static void checkVolume(BoundingBox b, AgentTask t) {
        if (Json.volume(b) > 4L * t.config.maxBlocksPerCall) throw new ToolException("That box has " + Json.volume(b) + " positions. Split it up.");
    }

    private static Map<BlockPos, BlockState> all(BoundingBox b, AgentTask t) {
        checkVolume(b, t);
        return Shapes.plan(b, "solid", false, Builder.air(), Builder.air());
    }

    private static JsonElement copy(AgentTask t, JsonObject a) throws InterruptedException {
        BoundingBox b = Json.box(a);
        checkVolume(b, t);
        t.checkRead(b);
        Mirror mirror = switch (Json.str(a, "mirror", "none")) { case "x" -> Mirror.FRONT_BACK; case "z" -> Mirror.LEFT_RIGHT; default -> Mirror.NONE; };
        Rotation rot = switch (Json.str(a, "rotation", "0")) { case "90" -> Rotation.CLOCKWISE_90; case "180" -> Rotation.CLOCKWISE_180; case "270" -> Rotation.COUNTERCLOCKWISE_90; default -> Rotation.NONE; };
        Map<BlockPos, BlockState> source = new LinkedHashMap<>();
        List<Runnable> jobs = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) {
            BlockPos q = p.immutable();
            jobs.add(() -> { BlockState s = t.level.getBlockState(q); if (!s.isAir()) source.put(q, s); });
        }
        t.inTicks(jobs);
        BlockPos corner = Json.pos(a, "to_corner");
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        if (Json.flag(a, "move")) source.keySet().forEach(p -> plan.put(p, Builder.air()));
        Map<BlockPos, BlockState> target = new LinkedHashMap<>();
        source.forEach((p, s) -> target.put(Shapes.transform(p, b, mirror, rot).offset(corner), s.mirror(mirror).rotate(rot)));
        plan.putAll(target);
        return Builder.place(t, plan);
    }

    private static JsonElement use(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos pos = Json.pos(a, "pos");
        t.checkInteract(pos);
        ItemStack stack = ItemStack.EMPTY;
        if (a.has("item")) {
            ResourceLocation id = ResourceLocation.tryParse(a.get("item").getAsString());
            var item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            if (item == null || item == Items.AIR) throw new ToolException("There is no item " + a.get("item") + " in this game.");
            if (item instanceof GameMasterBlockItem) throw new ToolException("Place this with place_blocks_batch, or with setblock in run_commands to give it data.");
            stack = t.held.is(item) ? t.held : new ItemStack(item, Json.num(a, "count", 1));
            t.held = stack;
        }
        Direction face = Direction.byName(Json.str(a, "face", "up"));
        ItemStack held = stack;
        JsonObject result = t.onServer(() -> {
            BlockState before = t.level.getBlockState(pos);
            if (before.isAir()) throw new ToolException("There is no block at " + pos.toShortString());
            for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) t.history.record(p);
            AABB around = new AABB(pos).inflate(16);
            Set<UUID> known = new HashSet<>();
            for (Entity e : t.level.getEntities(null, around)) known.add(e.getUUID());
            FakePlayer worker = FakePlayerFactory.get(t.level, WORKER);
            Vec3 hit = Vec3.atCenterOf(pos).relative(face, 0.5);
            Vec3 stand = hit.relative(face, 1);
            worker.setPos(stand.x, stand.y - worker.getEyeHeight(), stand.z);
            worker.getAbilities().instabuild = true;
            worker.getCooldowns().removeCooldown(held.getItem()); // this player never ticks, so cooldowns would never end
            worker.setShiftKeyDown(Json.flag(a, "sneak"));
            worker.setItemInHand(InteractionHand.MAIN_HAND, held);
            try {
                var outcome = worker.gameMode.useItemOn(worker, t.level, held, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, pos, false));
                for (Entity e : t.level.getEntities(null, around)) if (!known.contains(e.getUUID())) t.history.spawned(e);
                return Json.object("result", outcome, "before", Builder.name(before));
            } finally {
                worker.getInventory().clearContent();
                worker.setShiftKeyDown(false);
            }
        });
        t.sleepTicks(2);
        result.addProperty("after", t.onServer(() -> Builder.name(t.level.getBlockState(pos))));
        return result;
    }

    public static JsonObject counts(Map<String, Integer> m) {
        JsonObject o = new JsonObject();
        m.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(40).forEach(e -> o.addProperty(e.getKey(), e.getValue()));
        return o;
    }
}
