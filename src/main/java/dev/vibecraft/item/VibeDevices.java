package dev.vibecraft.item;

import dev.vibecraft.item.Abilities.Ability;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.ui.BuildPayload;
import dev.vibecraft.ui.Selections;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Staff, gauntlet and builder's wand. */
public final class VibeDevices {
    public static final DeferredItem<Staff> STAFF = VibeGear.ITEMS.register("vibe_staff", Staff::new);
    public static final DeferredItem<Gauntlet> GAUNTLET = VibeGear.ITEMS.register("vibe_gauntlet", Gauntlet::new);
    public static final DeferredItem<Wand> WAND = VibeGear.ITEMS.register("vibe_wand", Wand::new);

    private VibeDevices() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            Gauntlet.HELD.remove(e.getEntity().getUUID());
            Wand.CLIPS.remove(e.getEntity().getUUID());
        });
    }

    private static BlockHitResult look(Player p, double range) { return p.pick(range, 1, false) instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK ? b : null; }

    /** The block in the other hand, or stone. */
    private static BlockState material(Player p) { return p.getOffhandItem().getItem() instanceof BlockItem b ? b.getBlock().defaultBlockState() : Blocks.STONE.defaultBlockState(); }

    /** Reality Manipulator. */
    public static final class Staff extends Item implements Abilities.Holder {
        /** How far a creature can be banished from, and how far away it goes. */
        private static final int BANISH = 48;

        Staff() { super(VibeGear.properties()); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("spell", "bolt", "lightning", "teleport", "raise", "lower", "place", "paste", "banish"), Ability.of("size", "5", "9", "17", "3")); }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player instanceof ServerPlayer p) { cast(p, stack); p.getCooldowns().addCooldown(this, 8); }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        private static void cast(ServerPlayer p, ItemStack stack) {
            ServerLevel level = p.serverLevel();
            String spell = Abilities.get(stack, "spell");
            switch (spell) {
                case "bolt" -> VibeRanged.fire(level, p, VibeRanged.Kind.ENERGY, 4, 35 * VibeForge.strength(stack), 0);
                case "teleport" -> VibeSword.blink(level, p);
                case "banish" -> banish(p, level);
                default -> {
                    BlockHitResult at = look(p, 96);
                    if (at == null) ToolJobs.say(p, Component.translatable("message.vibecraft.look_at_block"));
                    else if (spell.equals("lightning")) strike(p, level, at, 30 * VibeForge.strength(stack));
                    else if (spell.equals("paste")) Wand.paste(p, at.getBlockPos().relative(at.getDirection()));
                    else ToolJobs.run(p, shape(p, level, at.getBlockPos(), spell, Integer.parseInt(Abilities.get(stack, "size"))));
                }
            }
        }

        /** Sends the first creature in view high up and far away. */
        private static void banish(ServerPlayer p, ServerLevel level) {
            Vec3 from = p.getEyePosition(), to = from.add(p.getLookAngle().scale(BANISH));
            VibeSword.along(level, p, from, to, 0.4, e -> e instanceof LivingEntity && !(e instanceof Player) && e.isAlive()).stream().findFirst().ifPresent(e -> {
                VibeSword.ray(level, from.subtract(0, 0.3, 0), e.getBoundingBox().getCenter(), false);
                double angle = p.getRandom().nextDouble() * Math.PI * 2;
                e.teleportTo(e.getX() + Math.cos(angle) * BANISH, level.getMaxBuildHeight() - 40, e.getZ() + Math.sin(angle) * BANISH);
            });
        }

        private static void strike(ServerPlayer p, ServerLevel level, BlockHitResult at, float damage) {
            VibeSword.lightning(level, at.getLocation());
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at.getBlockPos()).inflate(4), e -> !(e instanceof Player))) e.hurt(p.damageSources().indirectMagic(p, p), damage);
        }

        /** A round hill or basin that follows the ground, or a disc of the block in the other hand. */
        static Map<BlockPos, BlockState> shape(Player p, ServerLevel level, BlockPos at, String spell, int size) {
            Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
            int r = size / 2;
            for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d > r + 0.3) continue;
                if (spell.equals("place")) { plan.put(at.offset(x, 1, z), material(p)); continue; }
                BlockPos top = ground(level, at.offset(x, 0, z));
                int height = (int) Math.round(Math.cos(d / (r + 1) * Math.PI / 2) * Math.max(1, size / 3.0));
                if (spell.equals("raise")) raise(level, top, height, plan); else lower(level, top, height, plan);
            }
            return plan;
        }

        /** The highest solid block near this one in its column. */
        private static BlockPos ground(ServerLevel level, BlockPos top) {
            for (int i = 0; i < 16 && !isOpen(level, top.above()); i++) top = top.above();
            for (int i = 0; i < 16 && isOpen(level, top); i++) top = top.below();
            return top;
        }

        private static boolean isOpen(ServerLevel level, BlockPos b) {
            BlockState s = level.getBlockState(b);
            return s.isAir() || s.canBeReplaced();
        }

        private static void raise(ServerLevel level, BlockPos top, int height, Map<BlockPos, BlockState> plan) {
            BlockState ground = level.getBlockState(top), fill = ground.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : ground;
            plan.put(top, fill);
            for (int i = 1; i <= height; i++) plan.put(top.above(i), i == height ? ground : fill);
        }

        private static void lower(ServerLevel level, BlockPos top, int height, Map<BlockPos, BlockState> plan) {
            BlockState ground = level.getBlockState(top);
            for (int i = 0; i < height; i++) if (GearPolicy.get().mayTake(level, top.below(i), level.getBlockState(top.below(i)))) plan.put(top.below(i), Blocks.AIR.defaultBlockState());
            if (ground.is(Blocks.GRASS_BLOCK) && level.getBlockState(top.below(height)).is(Blocks.DIRT)) plan.put(top.below(height), ground);
        }

        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { VibeRanged.lore(lines, s, "staff", "staff_use"); }
    }

    /** Digital Control. The server decides what is grabbed and where it goes; the client only says that it uses the item. */
    public static final class Gauntlet extends Item implements Abilities.Holder {
        private static final int FIELD = 20;
        static final Map<UUID, Integer> HELD = new ConcurrentHashMap<>();

        Gauntlet() { super(VibeGear.properties()); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("control", "grab", "pull", "push", "gravity", "items", "pulse", "reach")); }
        @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return 72_000; }
        @Override public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.BOW; }

        private static boolean movable(Entity e) { return !(e instanceof Player) && e.isAlive() && (e instanceof LivingEntity || e instanceof ItemEntity || e instanceof FallingBlockEntity || e instanceof VehicleEntity || e instanceof PrimedTnt); }
        private static void move(Entity e, Vec3 v) { e.setDeltaMovement(v); e.hurtMarked = true; e.resetFallDistance(); }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            String mode = Abilities.get(stack, "control");
            if (mode.equals("grab")) {
                if (player instanceof ServerPlayer p) {
                    Vec3 eye = p.getEyePosition();
                    BlockHitResult wall = look(p, 32);
                    var found = VibeSword.along(p.serverLevel(), p, eye, wall == null ? eye.add(p.getLookAngle().scale(32)) : wall.getLocation(), 0.4, Gauntlet::movable);
                    if (found.isEmpty()) return InteractionResultHolder.fail(stack);
                    HELD.put(p.getUUID(), found.getFirst().getId());
                    level.playSound(null, p.blockPosition(), VibeSounds.GRAB.get(), SoundSource.PLAYERS, 1, 1);
                }
                player.startUsingItem(hand);
                return InteractionResultHolder.consume(stack);
            }
            if (player instanceof ServerPlayer p) { act(p, mode, stack); p.getCooldowns().addCooldown(this, mode.equals("pulse") ? 40 : 10); }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        static void act(ServerPlayer p, String mode, ItemStack stack) {
            switch (mode) {
                case "items" -> AreaWork.collectFar(p, 24);
                case "reach" -> reach(p);
                case "pulse" -> pulse(p, 16 * VibeForge.strength(stack));
                default -> field(p, mode);
            }
        }

        /** Uses a block from far away, with an empty hand. */
        private static void reach(ServerPlayer p) {
            BlockHitResult b = look(p, 48);
            if (b == null) return;
            p.gameMode.useItemOn(p, p.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND, b);
            VibeSword.ray(p.serverLevel(), p.getEyePosition().subtract(0, 0.4, 0), b.getLocation(), false);
        }

        /** Throws everything around the player back and hurts monsters. */
        private static void pulse(ServerPlayer p, float damage) {
            ServerLevel level = p.serverLevel();
            for (Entity e : level.getEntities(p, p.getBoundingBox().inflate(9), Gauntlet::movable)) {
                move(e, e.position().subtract(p.position()).normalize().scale(1.8).add(0, 0.6, 0));
                if (e instanceof Enemy) e.hurt(p.damageSources().indirectMagic(p, p), damage);
            }
            for (int i = 0; i < 60; i++) level.sendParticles(i % 5 == 0 ? VibeMode.PLASMA : VibeMode.ENERGY, p.getX() + Math.cos(i * Math.PI / 30) * 3, p.getY() + 0.8, p.getZ() + Math.sin(i * Math.PI / 30) * 3, 1, 0.1, 0.1, 0.1, 0);
            level.playSound(null, p.blockPosition(), VibeSounds.PULSE.get(), SoundSource.PLAYERS, 1, 1);
        }

        /** Pull, push and gravity work on everything in front of the player. */
        private static void field(ServerPlayer p, String mode) {
            ServerLevel level = p.serverLevel();
            Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
            for (Entity e : level.getEntities(p, p.getBoundingBox().inflate(FIELD), Gauntlet::movable)) {
                Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
                if (to.length() > FIELD || to.normalize().dot(look) < 0.8) continue;
                if (mode.equals("pull")) move(e, to.normalize().scale(-Math.min(2, to.length() * 0.15)).add(0, 0.2, 0));
                else if (mode.equals("push")) move(e, look.scale(2).add(0, 0.3, 0));
                else if (p.isShiftKeyDown()) e.setDeltaMovement(0, -3, 0);
                else if (e instanceof LivingEntity l) l.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 80, 2, false, false), p);
                level.sendParticles(VibeMode.ENERGY, e.getX(), e.getY(0.5), e.getZ(), 10, 0.3, 0.3, 0.3, 0);
            }
            level.playSound(null, p.blockPosition(), VibeSounds.GRAB.get(), SoundSource.PLAYERS, 1, 1.2f);
        }

        @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int left) {
            if (!(level instanceof ServerLevel server) || !(user instanceof ServerPlayer p)) return;
            Entity e = HELD.containsKey(p.getUUID()) ? server.getEntity(HELD.get(p.getUUID())) : null;
            if (e == null || !movable(e) || e.distanceTo(p) > 40) { HELD.remove(p.getUUID()); p.stopUsingItem(); return; }
            Vec3 goal = p.getEyePosition().add(p.getLookAngle().scale(4 + e.getBbWidth())).subtract(0, e.getBbHeight() / 2, 0);
            move(e, goal.subtract(e.position()).scale(0.35));
            if (left % 3 == 0) server.sendParticles(VibeMode.ENERGY, e.getX(), e.getY(0.5), e.getZ(), 3, e.getBbWidth() / 2, e.getBbHeight() / 3, e.getBbWidth() / 2, 0);
        }

        /** Letting go throws it; sneaking sets it down. */
        @Override public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int left) {
            Integer id = HELD.remove(user.getUUID());
            Entity e = id == null || level.isClientSide ? null : level.getEntity(id);
            if (e != null && movable(e)) move(e, user.isShiftKeyDown() ? Vec3.ZERO : user.getLookAngle().scale(2.5));
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { VibeRanged.lore(lines, s, "gauntlet", "gauntlet_use"); }
    }

    /** Architect's Tool. Blocks only, without the contents of chests, so nothing can be duplicated. */
    public static final class Wand extends Item implements Abilities.Holder {
        record Clip(int x, int y, int z, Map<BlockPos, BlockState> blocks) {
            Clip rotated() {
                Map<BlockPos, BlockState> out = new LinkedHashMap<>();
                blocks.forEach((p, s) -> out.put(new BlockPos(z - 1 - p.getZ(), p.getY(), p.getX()), s.rotate(Rotation.CLOCKWISE_90)));
                return new Clip(z, y, x, out);
            }
        }

        private static final int MAX_AREA = 300_000;
        static final Map<UUID, Clip> CLIPS = new ConcurrentHashMap<>();

        Wand() { super(VibeGear.properties()); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("build", "fill", "replace", "walls", "clear", "copy", "paste", "save", "ask_ai", "undo")); }

        /** Clicking blocks marks the area; with "paste" it places the copy there. */
        @Override public InteractionResult useOn(UseOnContext c) {
            if (c.getPlayer() instanceof ServerPlayer p && !(p instanceof FakePlayer)) {
                if (Abilities.get(c.getItemInHand(), "build").equals("paste")) paste(p, c.getClickedPos().relative(c.getClickedFace()));
                else Selections.click(p, c.getClickedPos());
            }
            return InteractionResult.sidedSuccess(c.getLevel().isClientSide);
        }

        /** Clicking the air does the chosen work on the marked area. Sneaking turns the copy. */
        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player instanceof ServerPlayer p) act(p, Abilities.get(stack, "build"));
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        public static void act(ServerPlayer p, String action) {
            Clip clip = CLIPS.get(p.getUUID());
            if (p.isShiftKeyDown() && clip != null) {
                CLIPS.put(p.getUUID(), clip.rotated());
                ToolJobs.say(p, Component.translatable("message.vibecraft.turned"));
                return;
            }
            if (action.equals("undo")) { command(p, "vibe undo"); return; }
            if (action.equals("paste")) { ToolJobs.say(p, Component.translatable(clip == null ? "message.vibecraft.copy_first" : "message.vibecraft.paste_where")); return; }
            Selections.Area a = Selections.of(p);
            if (a == null) { ToolJobs.say(p, Component.translatable("message.vibecraft.mark_first")); return; }
            BlockPos size = a.max().subtract(a.min()).offset(1, 1, 1);
            if ((long) size.getX() * size.getY() * size.getZ() > MAX_AREA) { ToolJobs.say(p, Component.translatable("message.vibecraft.too_big")); return; }
            switch (action) {
                case "ask_ai" -> command(p, "vibe");
                case "save" -> save(p, a);
                case "copy" -> copy(p, a, size);
                default -> ToolJobs.run(p, plan(p, a, action));
            }
        }

        private static void save(ServerPlayer p, Selections.Area a) {
            ToolJobs.run(p, t -> {
                var r = VibeCraft.service().runner(t).run("save_schematic", Json.object("name", "wand_" + System.currentTimeMillis() / 1000, "from", a.min(), "to", a.max()));
                if (r.error()) throw new ToolException(r.text());
            }, Component.translatable("message.vibecraft.saved"));
        }

        private static void copy(ServerPlayer p, Selections.Area a, BlockPos size) {
            Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
            for (BlockPos b : BlockPos.betweenClosed(a.min(), a.max())) blocks.put(b.subtract(a.min()), p.level().getBlockState(b));
            CLIPS.put(p.getUUID(), new Clip(size.getX(), size.getY(), size.getZ(), blocks));
            ToolJobs.say(p, Component.translatable("message.vibecraft.copied", blocks.size()));
        }

        /** For fill, replace, walls and clear. */
        private static Map<BlockPos, BlockState> plan(ServerPlayer p, Selections.Area a, String action) {
            Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
            BlockState with = action.equals("clear") ? Blocks.AIR.defaultBlockState() : material(p);
            for (BlockPos b : BlockPos.betweenClosed(a.min(), a.max())) {
                boolean edge = b.getX() == a.min().getX() || b.getX() == a.max().getX() || b.getZ() == a.min().getZ() || b.getZ() == a.max().getZ();
                if (action.equals("replace") && p.level().getBlockState(b).isAir() || action.equals("walls") && !edge) continue;
                plan.put(b.immutable(), with);
            }
            return plan;
        }

        private static void command(ServerPlayer p, String c) { p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), c); }

        static void paste(ServerPlayer p, BlockPos at) {
            Clip clip = CLIPS.get(p.getUUID());
            if (clip == null) { ToolJobs.say(p, Component.translatable("message.vibecraft.copy_first")); return; }
            Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
            clip.blocks.forEach((b, s) -> plan.put(at.offset(b), s));
            ToolJobs.run(p, plan);
        }

        /** While "paste" is chosen, the outline shows where the copy would go. */
        @Override public void inventoryTick(ItemStack stack, Level level, Entity owner, int slot, boolean held) {
            if (!(owner instanceof ServerPlayer p) || p.tickCount % 4 != 0) return;
            Clip clip = CLIPS.get(p.getUUID());
            if (!held || clip == null || !Abilities.get(stack, "build").equals("paste")) return;
            BlockHitResult hit = look(p, 6);
            if (hit == null) return;
            BlockPos at = hit.getBlockPos().relative(hit.getDirection());
            Selections.send(p, new BuildPayload(BuildPayload.SITE, at, at.offset(clip.x - 1, clip.y - 1, clip.z - 1), at, 0, 0));
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { VibeRanged.lore(lines, s, "wand", "tablet_block", "wand_air", "wand_sneak"); }
    }
}
