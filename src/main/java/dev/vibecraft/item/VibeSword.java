package dev.vibecraft.item;

import dev.vibecraft.item.Abilities.Ability;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/** Absolute Verdict: does not deal huge damage, it ends the fight. See {@link Elimination}. */
public final class VibeSword extends SwordItem implements Abilities.Holder {
    /** Bolts one shockwave draws at most; further targets fall without one. */
    private static final int MAX_LIGHTNING = 16;
    private static final List<Ability> ABILITIES = List.of(Ability.of("attack", "shockwave", "slash", "beam"), Ability.on("verdict"), Ability.of("range", "24", "48", "12"), Ability.on("effects"));

    VibeSword() {
        super(Tiers.NETHERITE, VibeGear.properties().attributes(SwordItem.createAttributes(Tiers.NETHERITE, 8, 16)
                .withModifierAdded(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(VibeGear.id("sword_reach"), 5, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)));
    }

    @Override public List<Ability> abilities() { return ABILITIES; }

    /** @return true when the verdict was spoken; false leaves it to a normal hit, for example against players who may not be eliminated */
    @Override public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
        LivingEntity target = Elimination.whole(entity);
        if (target == null || !Abilities.on(stack, "verdict")) return false;
        if (target instanceof Player && !(player instanceof net.minecraft.server.level.ServerPlayer s && GearPolicy.get().mayEliminatePlayers(s))) return false;
        if (player.level() instanceof ServerLevel level) verdict(level, player, stack, target);
        return true;
    }

    // Mobs and other mods that hit with the sword without a click.
    @Override public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (attacker instanceof Player p && target.level() instanceof ServerLevel level && Abilities.on(stack, "verdict") && !(target instanceof Player)) verdict(level, p, stack, target);
        return true;
    }

    private static Elimination.Result verdict(ServerLevel level, Player p, ItemStack stack, LivingEntity target) {
        var result = Elimination.eliminate(p, target);
        if (result == Elimination.Result.PROTECTED) p.displayClientMessage(Component.translatable("message.vibecraft.protected", target.getDisplayName()), true);
        else if (Abilities.on(stack, "effects")) {
            level.sendParticles(VibeMode.PLASMA, target.getX(), target.getY(0.5), target.getZ(), 24, target.getBbWidth() / 2, target.getBbHeight() / 3, target.getBbWidth() / 2, 0.1);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY(0.5), target.getZ(), 20, 0.2, 0.4, 0.2, 0.8);
        }
        return result;
    }

    /** Right click: the chosen attack. Sneaking: blink to where you look. */
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel server) {
            if (player.isShiftKeyDown()) blink(server, player);
            else switch (Abilities.get(stack, "attack")) {
                case "beam" -> beam(server, player, stack);
                case "slash" -> slash(server, player, stack);
                default -> shockwave(server, player);
            }
            player.getCooldowns().addCooldown(this, player.isShiftKeyDown() ? 10 : 30);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(VibeGear.energy("tooltip.vibecraft.verdict"));
        lines.add(VibeGear.hint("sword_attack"));
        lines.add(VibeGear.hint("blink"));
        Abilities.describe(stack, lines);
        lines.add(VibeGear.AUTHOR);
    }

    /** Never players, and never tamed animals, whatever the reach. */
    private static boolean fairGame(Player p, Entity e) { return e != p && e.isAlive() && !(e instanceof Player) && !(e instanceof TamableAnimal t && t.isTame()) && Elimination.whole(e) != null; }

    private static int range(ItemStack stack) { return Integer.parseInt(Abilities.get(stack, "range")); }

    /** Monsters all around. Villagers, pets, animals and players are left alone. @return how many were hit */
    public static int shockwave(ServerLevel level, Player player) {
        ItemStack stack = player.getMainHandItem();
        int hit = 0, range = stack.getItem() instanceof VibeSword ? range(stack) : 24;
        boolean effects = !(stack.getItem() instanceof VibeSword) || Abilities.on(stack, "effects");
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(range), e -> e instanceof Enemy && e.isAlive())) {
            if (effects && hit < MAX_LIGHTNING) lightning(level, e.position());
            hit++;
            Elimination.eliminate(player, e);
        }
        if (effects) for (int r = 2; r <= range; r += 2) for (int i = 0; i < r * 5; i++) {
            double a = Math.PI * 2 * i / (r * 5);
            level.sendParticles(r % 6 == 0 ? VibeMode.PLASMA : VibeMode.ENERGY, player.getX() + Math.cos(a) * r, player.getY() + 0.3, player.getZ() + Math.sin(a) * r, 1, 0, 0.1, 0, 0.01);
        }
        level.playSound(null, player.blockPosition(), VibeSounds.PULSE.get(), SoundSource.PLAYERS, 1, 1.3f);
        return hit;
    }

    static void lightning(ServerLevel level, Vec3 at) {
        var bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt == null) return;
        bolt.moveTo(at);
        bolt.setVisualOnly(true);
        level.addFreshEntity(bolt);
    }

    /** A wave of energy that flies forward in an arc. */
    public static int slash(ServerLevel level, Player p, ItemStack stack) {
        int range = range(stack) / 2, hit = 0;
        Vec3 look = p.getLookAngle(), eye = p.getEyePosition();
        for (Entity e : level.getEntities(p, p.getBoundingBox().inflate(range), e -> fairGame(p, e))) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            if (to.length() > range + 1 || to.normalize().dot(look) < 0.6 || !p.hasLineOfSight(e)) continue;
            if (verdict(level, p, stack, Elimination.whole(e)) != Elimination.Result.PROTECTED) hit++;
        }
        Vec3 side = look.cross(new Vec3(0, 1, 0)).lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : look.cross(new Vec3(0, 1, 0)).normalize(), up = side.cross(look);
        if (Abilities.on(stack, "effects")) for (int d = 2; d <= range; d += 3) for (double a = -0.9; a <= 0.9; a += 0.6 / d) {
            Vec3 at = eye.add(look.scale(Math.cos(a) * d)).add(side.scale(Math.sin(a) * d)).add(up.scale(Math.sin(a) * d * 0.35 - 0.3));
            level.sendParticles(Math.abs(a) > 0.7 ? VibeMode.PLASMA : VibeMode.ENERGY, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
        level.playSound(null, p.blockPosition(), VibeSounds.SLASH.get(), SoundSource.PLAYERS, 1, 1);
        return hit;
    }

    /** Straight through every creature in the way, until a block stops it. */
    public static int beam(ServerLevel level, Player p, ItemStack stack) {
        Vec3 from = p.getEyePosition(), far = from.add(p.getLookAngle().scale(range(stack) * 3));
        Vec3 to = level.clip(new ClipContext(from, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getLocation();
        int hit = 0;
        for (Entity e : along(level, p, from, to, 0.6, e -> fairGame(p, e))) if (verdict(level, p, stack, Elimination.whole(e)) != Elimination.Result.PROTECTED) hit++;
        if (Abilities.on(stack, "effects")) ray(level, from.add(p.getLookAngle()).subtract(0, 0.25, 0), to, true);
        level.playSound(null, p.blockPosition(), VibeSounds.BEAM.get(), SoundSource.PLAYERS, 1, 1);
        return hit;
    }

    /** Creatures touched by a line, nearest first. */
    static List<Entity> along(ServerLevel level, Player p, Vec3 from, Vec3 to, double width, Predicate<Entity> who) {
        return level.getEntities(p, new AABB(from, to).inflate(width + 1), who).stream().filter(e -> e.getBoundingBox().inflate(width).clip(from, to).isPresent() || e.getBoundingBox().contains(from))
                .sorted(Comparator.comparingDouble(e -> e.distanceToSqr(from))).toList();
    }

    static void ray(ServerLevel level, Vec3 from, Vec3 to, boolean strong) {
        Vec3 d = to.subtract(from);
        int n = (int) Math.min(200, d.length() * 2);
        for (int i = 0; i <= n; i++) {
            Vec3 at = from.add(d.scale(n == 0 ? 0 : i / (double) n));
            level.sendParticles(strong && i % 3 == 0 ? VibeMode.PLASMA : VibeMode.ENERGY, at.x, at.y, at.z, 1, 0.02, 0.02, 0.02, 0);
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, to.x, to.y, to.z, 15, 0.1, 0.1, 0.1, 0.5);
    }

    /** In front of the block being looked at, or 100 blocks ahead. */
    public static Vec3 blinkTarget(Player player) {
        var hit = player.pick(100, 1, false);
        Vec3 to = hit.getLocation();
        if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK) to = Vec3.atBottomCenterOf(b.getBlockPos().relative(b.getDirection()));
        return to;
    }

    static void blink(ServerLevel level, Player player) { teleport(level, player, blinkTarget(player)); }

    static void teleport(ServerLevel level, Player player, Vec3 to) {
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, player.getX(), player.getY() + 1, player.getZ(), 60, 0.3, 0.8, 0.3, 0.05);
        player.stopRiding();
        player.teleportTo(to.x, to.y, to.z);
        player.resetFallDistance();
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, to.x, to.y + 1, to.z, 60, 0.3, 0.8, 0.3, 0.05);
        level.playSound(null, player.blockPosition(), VibeSounds.TELEPORT.get(), SoundSource.PLAYERS, 1, 1);
    }
}
