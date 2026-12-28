package dev.vibecraft.item;

import dev.vibecraft.item.Abilities.Ability;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Bow and crossbow, which shoot energy instead of arrows. */
public final class VibeRanged {
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, VibeCraft.MOD_ID);
    public static final DeferredHolder<EntityType<?>, EntityType<Bolt>> BOLT = ENTITIES.register("energy_bolt", () -> EntityType.Builder.<Bolt>of(Bolt::new, MobCategory.MISC).sized(0.4f, 0.4f).clientTrackingRange(8).updateInterval(1).build("energy_bolt"));
    public static final DeferredItem<Bow> BOW = VibeGear.ITEMS.register("vibe_bow", Bow::new);
    public static final DeferredItem<Crossbow> CROSSBOW = VibeGear.ITEMS.register("vibe_crossbow", Crossbow::new);

    private VibeRanged() {}

    static void register(IEventBus modBus) { ENTITIES.register(modBus); }

    public enum Kind { ENERGY, EXPLOSIVE, TELEPORT, LIGHTNING, PIERCING }

    static Bolt fire(ServerLevel level, LivingEntity shooter, Kind kind, float speed, float damage, float yaw) {
        Bolt b = new Bolt(BOLT.get(), level);
        b.setOwner(shooter);
        b.getEntityData().set(Bolt.KIND, kind.ordinal());
        b.damage = damage;
        b.setPos(shooter.getX(), shooter.getEyeY() - 0.15, shooter.getZ());
        Vec3 d = Vec3.directionFromRotation(shooter.getXRot(), shooter.getYRot() + yaw);
        b.shoot(d.x, d.y, d.z, speed, 0);
        level.addFreshEntity(b);
        level.playSound(null, shooter.blockPosition(), VibeSounds.BOLT.get(), SoundSource.PLAYERS, 0.8f, 0.9f + level.random.nextFloat() * 0.2f);
        return b;
    }

    public static final class Bow extends BowItem implements Abilities.Holder {
        Bow() { super(VibeGear.properties()); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("bolt", "energy", "explosive", "teleport", "lightning")); }
        /** Never needs arrows. */
        @Override public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) { p.startUsingItem(hand); return InteractionResultHolder.consume(p.getItemInHand(hand)); }
        @Override public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int left) {
            float power = getPowerForTime((getUseDuration(stack, user) - left) * 2); // draws twice as fast
            if (power < 0.1f || !(level instanceof ServerLevel server)) return;
            fire(server, user, Kind.valueOf(Abilities.get(stack, "bolt").toUpperCase(Locale.ROOT)), 1 + power * 3.5f, 30 * power * VibeForge.strength(stack), 0);
            if (user instanceof Player p) p.awardStat(Stats.ITEM_USED.get(this));
        }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { lore(lines, s, "bow"); }
    }

    public static final class Crossbow extends CrossbowItem implements Abilities.Holder {
        Crossbow() { super(VibeGear.properties()); }
        @Override public List<Ability> abilities() { return List.of(Ability.of("bolt", "energy", "piercing", "explosive"), Ability.off("triple")); }
        /** Always loaded: one bolt per click, four a second. */
        @Override public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
            ItemStack stack = p.getItemInHand(hand);
            if (level instanceof ServerLevel server) {
                Kind kind = Kind.valueOf(Abilities.get(stack, "bolt").toUpperCase(Locale.ROOT));
                for (float yaw : Abilities.on(stack, "triple") ? new float[]{-8, 0, 8} : new float[]{0}) fire(server, p, kind, 4.5f, 22 * VibeForge.strength(stack), yaw);
                p.getCooldowns().addCooldown(this, 5);
                p.awardStat(Stats.ITEM_USED.get(this));
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        /** Shown and held as loaded. */
        @Override public void inventoryTick(ItemStack stack, Level level, Entity owner, int slot, boolean held) { if (!level.isClientSide && !isCharged(stack)) stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW))); }
        @Override public boolean useOnRelease(ItemStack stack) { return false; }
        @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { lore(lines, s, "crossbow"); }
    }

    static void lore(List<Component> lines, ItemStack stack, String title, String... hints) {
        lines.add(VibeGear.energy("tooltip.vibecraft." + title));
        for (String h : hints) lines.add(VibeGear.hint(h));
        if (VibeForge.power(stack) > 0) lines.add(Component.translatable("tooltip.vibecraft.power", VibeForge.power(stack)).withStyle(net.minecraft.ChatFormatting.RED));
        Abilities.describe(stack, lines);
        lines.add(VibeGear.AUTHOR);
    }

    /** A flying charge of energy. */
    public static final class Bolt extends Projectile {
        private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(Bolt.class, EntityDataSerializers.INT);
        private float damage = 20;
        private final Set<Integer> pierced = new HashSet<>();

        public Bolt(EntityType<? extends Bolt> type, Level level) { super(type, level); }

        public Kind kind() { return Kind.values()[Math.clamp(entityData.get(KIND), 0, Kind.values().length - 1)]; }
        @Override protected void defineSynchedData(SynchedEntityData.Builder b) { b.define(KIND, 0); }
        @Override public boolean shouldBeSaved() { return false; }
        @Override protected void readAdditionalSaveData(CompoundTag tag) { super.readAdditionalSaveData(tag); }

        @Override public void tick() {
            super.tick();
            HitResult hit = ProjectileUtil.getHitResultOnMoveVector(this, this::canHitEntity);
            if (hit.getType() != HitResult.Type.MISS && !net.neoforged.neoforge.event.EventHooks.onProjectileImpact(this, hit)) hitTargetOrDeflectSelf(hit);
            if (isRemoved()) return;
            Vec3 v = getDeltaMovement();
            setPos(position().add(v));
            ProjectileUtil.rotateTowardsMovement(this, 1);
            if (level().isClientSide) for (int i = 0; i < 3; i++) level().addParticle(kind() == Kind.EXPLOSIVE || kind() == Kind.LIGHTNING ? VibeMode.PLASMA : VibeMode.ENERGY, getX() - v.x * i / 3, getY() + 0.2 - v.y * i / 3, getZ() - v.z * i / 3, 0, 0, 0);
            else if (tickCount > 80 || !level().isLoaded(blockPosition())) discard();
        }

        @Override protected boolean canHitEntity(Entity e) {
            if (pierced.contains(e.getId()) || e instanceof Bolt) return false;
            return super.canHitEntity(e) && !(e instanceof Player target && getOwner() instanceof Player shooter && !shooter.canHarmPlayer(target));
        }

        @Override protected void onHitEntity(EntityHitResult r) {
            if (!(level() instanceof ServerLevel level)) return;
            Entity e = r.getEntity();
            e.invulnerableTime = 0; // fast bolts would otherwise be lost
            e.hurt(getOwner() instanceof LivingEntity o ? damageSources().mobProjectile(this, o) : damageSources().magic(), damage);
            if (kind() == Kind.PIERCING) { pierced.add(e.getId()); return; }
            burst(level, r.getLocation());
        }

        @Override protected void onHitBlock(BlockHitResult r) {
            super.onHitBlock(r);
            if (level() instanceof ServerLevel level) burst(level, r.getLocation().add(Vec3.atLowerCornerOf(r.getDirection().getNormal()).scale(0.3)));
        }

        private void burst(ServerLevel level, Vec3 at) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 12, 0.1, 0.1, 0.1, 0.4);
            switch (kind()) {
                case EXPLOSIVE -> level.explode(this, at.x, at.y, at.z, 3.5f, GearPolicy.get().weaponsBreakBlocks ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
                case LIGHTNING -> {
                    VibeSword.lightning(level, at);
                    for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(4), this::canHitEntity)) if (e != getOwner()) e.hurt(getOwner() instanceof LivingEntity o ? damageSources().indirectMagic(this, o) : damageSources().magic(), damage / 2);
                }
                case TELEPORT -> { if (getOwner() instanceof Player p && p.level() == level) VibeSword.teleport(level, p, at); }
                default -> { }
            }
            discard();
        }
    }
}
