package dev.vibecraft.item;

import dev.vibecraft.item.Abilities.Ability;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.IShearable;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pickaxe, axe, shovel, hoe and shears. */
public final class VibeTools {
    private static final Ability AREA = Ability.of("area", "sneak_3x3", "3x3", "5x5", "7x7", "3x3x3", "5x5x5", "off"), DROPS = Ability.of("drops", "normal", "fortune", "silk_touch"), COLLECT = Ability.off("collect");

    public static final DeferredItem<Axe> AXE = VibeGear.ITEMS.register("vibe_axe", Axe::new);
    public static final DeferredItem<Shovel> SHOVEL = VibeGear.ITEMS.register("vibe_shovel", Shovel::new);
    public static final DeferredItem<Hoe> HOE = VibeGear.ITEMS.register("vibe_hoe", Hoe::new);
    public static final DeferredItem<Shears> SHEARS = VibeGear.ITEMS.register("vibe_shears", Shears::new);

    /** How far the shovel works up and down from the new ground. */
    private static final int CLEAR_ABOVE = 32, FILL_BELOW = 12;

    private VibeTools() {}

    /** A tool that takes more than the block the player broke. */
    private interface Digger { List<BlockPos> more(ServerPlayer p, ItemStack tool, BlockPos pos, BlockState state); }

    static void register() {
        // An event rather than mineBlock, which the game skips in creative mode.
        NeoForge.EVENT_BUS.addListener((BlockEvent.BreakEvent e) -> {
            if (AreaWork.working || !(e.getPlayer() instanceof ServerPlayer p) || e.isCanceled() || !(p.getMainHandItem().getItem() instanceof Digger d)) return;
            List<BlockPos> more = new ArrayList<>(d.more(p, p.getMainHandItem(), e.getPos().immutable(), e.getState()));
            boolean collect = Abilities.on(p.getMainHandItem(), "collect");
            if (collect) more.add(e.getPos().immutable()); // gone by then, but its drops lie there
            AreaWork.start(p, more, collect);
        });
    }

    private static List<BlockPos> area(ServerPlayer p, ItemStack tool, BlockPos pos) {
        String size = Abilities.get(tool, "area");
        if (size.equals("sneak_3x3")) size = p.isShiftKeyDown() ? "3x3" : "off";
        else if (p.isShiftKeyDown()) size = "off";
        return size.equals("off") ? List.of() : AreaWork.square(pos, AreaWork.face(p), size, b -> GearPolicy.get().mayTake(p.level(), b, p.level().getBlockState(b)));
    }

    private static void lore(List<Component> lines, ItemStack stack, String title, String... hints) {
        lines.add(VibeGear.energy("tooltip.vibecraft." + title));
        for (String h : hints) lines.add(VibeGear.hint(h));
        Abilities.describe(stack, lines);
        lines.add(VibeGear.AUTHOR);
    }

    /** Infinite Excavation. */
    public static final class Pickaxe extends PickaxeItem implements Abilities.Holder, Digger {
        Pickaxe() { super(Tiers.NETHERITE, VibeGear.properties().attributes(createAttributes(Tiers.NETHERITE, 4, 0))); }
        @Override public List<Ability> abilities() { return List.of(AREA, Ability.off("vein"), DROPS, COLLECT); }
        @Override public float getDestroySpeed(ItemStack stack, BlockState state) { return 100_000; }
        @Override public boolean isCorrectToolForDrops(ItemStack stack, BlockState state) { return true; }
        @Override public List<BlockPos> more(ServerPlayer p, ItemStack tool, BlockPos pos, BlockState state) {
            Level level = p.level();
            if (!Abilities.on(tool, "vein") || !state.is(Tags.Blocks.ORES)) return area(p, tool, pos);
            return AreaWork.connected(pos, Math.min(512, GearPolicy.get().maxBlocksPerUse), 32, b -> level.isLoaded(b) && level.getBlockState(b).is(state.getBlock()));
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { lore(lines, s, "excavation", "sneak_dig"); }
    }

    /** Nature Breaker. */
    public static final class Axe extends AxeItem implements Abilities.Holder, Digger {
        Axe() { super(Tiers.NETHERITE, VibeGear.properties().attributes(createAttributes(Tiers.NETHERITE, 8, -2))); }
        @Override public List<Ability> abilities() { return List.of(Ability.on("tree"), Ability.on("leaves"), new Ability("area", List.of("off", "3x3", "5x5", "7x7")), DROPS, COLLECT); }
        @Override public float getDestroySpeed(ItemStack stack, BlockState state) { return super.isCorrectToolForDrops(stack, state) || state.is(BlockTags.LEAVES) || state.is(BlockTags.MINEABLE_WITH_AXE) ? 100_000 : 1; }
        @Override public List<BlockPos> more(ServerPlayer p, ItemStack tool, BlockPos pos, BlockState state) {
            if (p.isShiftKeyDown()) return List.of();
            if (Abilities.on(tool, "tree") && state.is(BlockTags.LOGS)) return tree(p.level(), pos, Abilities.on(tool, "leaves"));
            return state.is(BlockTags.MINEABLE_WITH_AXE) || state.is(BlockTags.LEAVES) ? area(p, tool, pos) : List.of();
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { lore(lines, s, "nature", "tree", "tree_sneak"); }
    }

    /** All logs of the tree and the leaves that grew from them. Empty for logs without natural leaves: those are part of a building. */
    static List<BlockPos> tree(Level level, BlockPos from, boolean leaves) {
        int limit = GearPolicy.get().maxBlocksPerUse;
        List<BlockPos> logs = AreaWork.connected(from, Math.min(1024, limit), 40, b -> level.isLoaded(b) && level.getBlockState(b).is(BlockTags.LOGS));
        List<BlockPos> crown = new ArrayList<>();
        Deque<BlockPos> open = new ArrayDeque<>(logs);
        open.add(from);
        Set<BlockPos> seen = new HashSet<>(open);
        while (!open.isEmpty() && logs.size() + crown.size() < limit) {
            BlockPos at = open.poll();
            BlockState here = level.getBlockState(at);
            int distance = here.hasProperty(LeavesBlock.DISTANCE) ? here.getValue(LeavesBlock.DISTANCE) : 0;
            for (Direction d : Direction.values()) {
                BlockPos n = at.relative(d);
                BlockState s = level.getBlockState(n);
                // Leaves count their distance to the nearest log, so following rising numbers stays inside this tree.
                if (!s.hasProperty(LeavesBlock.DISTANCE) || s.getValue(LeavesBlock.PERSISTENT) || s.getValue(LeavesBlock.DISTANCE) <= distance || !seen.add(n)) continue;
                crown.add(n);
                open.add(n);
            }
        }
        if (crown.isEmpty()) return List.of();
        if (leaves) logs.addAll(crown);
        return logs;
    }

    /** Terrain Architect. */
    public static final class Shovel extends ShovelItem implements Abilities.Holder, Digger {
        Shovel() { super(Tiers.NETHERITE, VibeGear.properties().attributes(createAttributes(Tiers.NETHERITE, 3, 0))); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("terrain", "path", "flatten", "level", "clear"), Ability.of("size", "9", "17", "33", "5"), AREA, DROPS, COLLECT); }
        @Override public float getDestroySpeed(ItemStack stack, BlockState state) { return state.is(BlockTags.MINEABLE_WITH_SHOVEL) ? 100_000 : 1; }
        @Override public List<BlockPos> more(ServerPlayer p, ItemStack tool, BlockPos pos, BlockState state) {
            return state.is(BlockTags.MINEABLE_WITH_SHOVEL) ? area(p, tool, pos).stream().filter(b -> p.level().getBlockState(b).is(BlockTags.MINEABLE_WITH_SHOVEL)).toList() : List.of();
        }
        @Override public InteractionResult useOn(UseOnContext c) {
            String mode = Abilities.get(c.getItemInHand(), "terrain");
            if (mode.equals("path")) return super.useOn(c);
            if (c.getPlayer() instanceof ServerPlayer p) ToolJobs.run(p, terrain(p.serverLevel(), c.getClickedPos(), mode, Integer.parseInt(Abilities.get(c.getItemInHand(), "size"))));
            return InteractionResult.sidedSuccess(c.getLevel().isClientSide);
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { lore(lines, s, "architect", "terrain", "sneak_dig"); }
    }

    /** The blocks that make the ground flat: at the clicked height, or at the average height for "level". "clear" only removes what stands on it. */
    static Map<BlockPos, BlockState> terrain(ServerLevel level, BlockPos at, String mode, int size) {
        int r = size / 2, y = mode.equals("level") ? averageHeight(level, at, size) : at.getY();
        BlockState top = level.getBlockState(at), fill = top.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : top;
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        for (int up = CLEAR_ABOVE; up >= 1; up--) for (BlockPos p : BlockPos.betweenClosed(at.getX() - r, y + up, at.getZ() - r, at.getX() + r, y + up, at.getZ() + r))
            if (GearPolicy.get().mayTake(level, p, level.getBlockState(p))) plan.put(p.immutable(), Blocks.AIR.defaultBlockState());
        if (!mode.equals("clear")) for (BlockPos p : BlockPos.betweenClosed(at.getX() - r, y, at.getZ() - r, at.getX() + r, y, at.getZ() + r)) fillBelow(level, p.immutable(), top, fill, plan);
        return plan;
    }

    private static int averageHeight(ServerLevel level, BlockPos at, int size) {
        int r = size / 2, y = at.getY();
        long sum = 0;
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) sum += Math.clamp(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX() + x, at.getZ() + z) - 1, y - 16, y + 16);
        return Math.round(sum / (float) (size * size));
    }

    /** From the new surface down to the first solid block. */
    private static void fillBelow(ServerLevel level, BlockPos surface, BlockState top, BlockState fill, Map<BlockPos, BlockState> plan) {
        for (int down = 0; down < FILL_BELOW; down++) {
            BlockPos b = surface.below(down);
            BlockState s = level.getBlockState(b);
            if (!s.isAir() && !s.canBeReplaced() && s.getFluidState().isEmpty()) return;
            plan.put(b, down == 0 ? top : fill);
        }
    }

    /** World Reclaimer. */
    public static final class Hoe extends HoeItem implements Abilities.Holder {
        Hoe() { super(Tiers.NETHERITE, VibeGear.properties().attributes(createAttributes(Tiers.NETHERITE, -3, 0))); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("size", "9", "5", "3", "1"), Ability.on("replant"), DROPS, COLLECT); }
        @Override public float getDestroySpeed(ItemStack stack, BlockState state) { return state.is(BlockTags.MINEABLE_WITH_HOE) ? 100_000 : 1; }

        /** Harvests what is ripe, otherwise tills the ground. Sneaking lets everything grow. */
        @Override public InteractionResult useOn(UseOnContext c) {
            if (!(c.getPlayer() instanceof ServerPlayer p)) return InteractionResult.sidedSuccess(c.getLevel().isClientSide);
            ServerLevel level = p.serverLevel();
            BlockPos clicked = c.getClickedPos(), at = level.getBlockState(clicked).getCollisionShape(level, clicked).isEmpty() ? clicked.below() : clicked;
            int r = Integer.parseInt(Abilities.get(c.getItemInHand(), "size")) / 2;
            List<BlockPos> plants = new ArrayList<>();
            for (BlockPos b : BlockPos.betweenClosed(at.offset(-r, 0, -r), at.offset(r, 2, r))) plants.add(b.immutable());
            if (p.isShiftKeyDown()) return grow(level, plants) ? InteractionResult.SUCCESS : InteractionResult.PASS;
            if (harvest(p, c.getItemInHand(), plants)) return InteractionResult.SUCCESS;
            if (!till(p, at, r)) return super.useOn(c);
            level.playSound(null, at, SoundEvents.HOE_TILL, SoundSource.BLOCKS, 1, 1);
            return InteractionResult.SUCCESS;
        }

        /** As much bone meal as each plant takes. */
        private static boolean grow(ServerLevel level, List<BlockPos> plants) {
            boolean any = false;
            for (BlockPos b : plants) for (int i = 0; i < 8; i++) {
                BlockState s = level.getBlockState(b);
                if (!(s.getBlock() instanceof BonemealableBlock g) || s.is(Blocks.GRASS_BLOCK) || !g.isValidBonemealTarget(level, b, s)) break;
                g.performBonemeal(level, level.random, b, s);
                if (i == 0) level.levelEvent(LevelEvent.PARTICLES_AND_SOUND_PLANT_GROWTH, b, 5);
                any = true;
            }
            return any;
        }

        private static boolean harvest(ServerPlayer p, ItemStack hoe, List<BlockPos> plants) {
            Level level = p.level();
            boolean collect = Abilities.on(hoe, "collect"), replant = Abilities.on(hoe, "replant"), any = false;
            for (BlockPos b : plants) {
                BlockState young = young(level.getBlockState(b));
                if (young == null) continue;
                AreaWork.working = true;
                try { if (!p.gameMode.destroyBlock(b)) continue; } finally { AreaWork.working = false; }
                if (replant && young.canSurvive(level, b)) level.setBlockAndUpdate(b, young);
                if (collect) AreaWork.collect(p, new AABB(b).inflate(1));
                any = true;
            }
            return any;
        }

        private static boolean till(ServerPlayer p, BlockPos at, int r) {
            Level level = p.level();
            boolean any = false;
            for (BlockPos b : BlockPos.betweenClosed(at.offset(-r, 0, -r), at.offset(r, 0, r))) {
                BlockState s = level.getBlockState(b), above = level.getBlockState(b.above());
                if (!tillable(s) || !above.isAir() && !above.canBeReplaced()) continue;
                if (NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, b.immutable(), s, p) {}).isCanceled()) continue; // protected by another mod
                if (!above.isAir()) level.destroyBlock(b.above(), true, p);
                level.setBlockAndUpdate(b.immutable(), Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, FarmBlock.MAX_MOISTURE));
                any = true;
            }
            return any;
        }

        private static boolean tillable(BlockState s) { return s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.ROOTED_DIRT); }

        /** The freshly planted form of a ripe plant, or null when it is not ripe. */
        private static BlockState young(BlockState s) {
            if (s.getBlock() instanceof CropBlock crop) return crop.isMaxAge(s) ? crop.getStateForAge(0) : null;
            if (s.is(Blocks.NETHER_WART)) return s.getValue(NetherWartBlock.AGE) == 3 ? s.setValue(NetherWartBlock.AGE, 0) : null;
            if (s.is(Blocks.COCOA)) return s.getValue(CocoaBlock.AGE) == 2 ? s.setValue(CocoaBlock.AGE, 0) : null;
            return null;
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { lore(lines, s, "reclaimer", "farm", "grow"); }
    }

    public static final class Shears extends ShearsItem implements Abilities.Holder, Digger {
        Shears() { super(VibeGear.properties().component(DataComponents.TOOL, ShearsItem.createToolProperties())); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("area", "5x5x5", "3x3", "3x3x3", "9x9x9", "off"), Ability.on("herd"), COLLECT); }
        private static boolean soft(BlockState s) { return s.is(BlockTags.LEAVES) || s.is(BlockTags.WOOL) || s.is(Blocks.COBWEB) || s.is(Blocks.VINE) || s.getBlock() instanceof IShearable; }
        @Override public float getDestroySpeed(ItemStack stack, BlockState state) { return soft(state) ? 100_000 : 1; }
        @Override public List<BlockPos> more(ServerPlayer p, ItemStack tool, BlockPos pos, BlockState state) {
            return soft(state) && !state.is(BlockTags.WOOL) ? area(p, tool, pos).stream().filter(b -> soft(p.level().getBlockState(b)) && !p.level().getBlockState(b).is(BlockTags.WOOL)).toList() : List.of();
        }

        /** One click shears the whole herd. */
        @Override public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity entity, InteractionHand hand) {
            if (!(entity instanceof IShearable)) return InteractionResult.PASS;
            if (!(player.level() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
            int done = 0;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(Abilities.on(stack, "herd") ? 12 : 0.01), e -> e == entity || e.getType() == entity.getType() && Abilities.on(stack, "herd"))) {
                IShearable s = (IShearable) e;
                if (!s.isShearable(player, stack, level, e.blockPosition())) continue;
                s.onSheared(player, stack, level, e.blockPosition()).forEach(d -> s.spawnShearedDrop(level, e.blockPosition(), d));
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, e.getX(), e.getY(0.6), e.getZ(), 8, 0.3, 0.3, 0.3, 0.1);
                done++;
            }
            if (done > 0 && Abilities.on(stack, "collect") && player instanceof ServerPlayer p) AreaWork.collect(p, entity.getBoundingBox().inflate(13));
            return done > 0 ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { lore(lines, s, "shears", "shears_leaves", "shears_herd"); }
    }
}
