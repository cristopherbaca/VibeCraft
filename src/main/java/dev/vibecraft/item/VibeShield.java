package dev.vibecraft.item;

import dev.vibecraft.item.Abilities.Ability;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Absolute Defense: blocks everything from every side, throws it back, and can raise a barrier. */
public final class VibeShield extends ShieldItem implements Abilities.Holder {
    public static final DeferredItem<VibeShield> SHIELD = VibeGear.ITEMS.register("vibe_shield", VibeShield::new);
    private static final int SECONDS = 10;
    private static final double RADIUS = 4.5;
    private static final Map<UUID, Integer> BARRIERS = new ConcurrentHashMap<>();
    private static boolean reflecting;

    VibeShield() {
        super(VibeGear.properties().attributes(ItemAttributeModifiers.builder().add(Attributes.KNOCKBACK_RESISTANCE, new AttributeModifier(VibeGear.id("shield"), 1, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.HAND).build()));
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(VibeShield::block);
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post e) -> { if (e.getEntity() instanceof ServerPlayer p) barrier(p); });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) -> BARRIERS.remove(e.getEntity().getUUID()));
    }

    @Override public List<Ability> abilities() { return List.of(Ability.on("reflect"), Ability.on("barrier")); }

    /** Sneaking raises the barrier; holding it up blocks as usual, but from all sides. */
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack stack = p.getItemInHand(hand);
        if (!p.isShiftKeyDown() || !Abilities.on(stack, "barrier")) return super.use(level, p, hand);
        if (level instanceof ServerLevel server) raise(server, p);
        p.getCooldowns().addCooldown(this, 20 * SECONDS * 3);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    public static void raise(ServerLevel level, Player p) {
        BARRIERS.put(p.getUUID(), 20 * SECONDS);
        level.playSound(null, p.blockPosition(), VibeSounds.BARRIER.get(), SoundSource.PLAYERS, 1, 1);
    }

    private static void block(LivingIncomingDamageEvent e) {
        LivingEntity w = e.getEntity();
        if (e.isCanceled() || e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY) || w.level().isClientSide) return;
        boolean barrier = BARRIERS.containsKey(w.getUUID()), up = w.isUsingItem() && w.getUseItem().getItem() instanceof VibeShield;
        if (!barrier && !up) return;
        e.setCanceled(true);
        w.level().broadcastEntityEvent(w, (byte) 29); // the sound of a shield
        if (up && !Abilities.on(w.getUseItem(), "reflect") || reflecting) return;
        reflecting = true; // two of these shields must not throw the same hit back and forth
        try {
            if (e.getSource().getDirectEntity() instanceof Projectile shot) shot.deflect(ProjectileDeflection.REVERSE, w, w, w instanceof Player);
            else if (e.getSource().getEntity() instanceof LivingEntity a && a != w && !(a instanceof Player t && w instanceof Player p && !p.canHarmPlayer(t))) a.hurt(w.damageSources().thorns(w), e.getAmount());
        } finally { reflecting = false; }
    }

    static void barrier(ServerPlayer p) {
        Integer left = BARRIERS.get(p.getUUID());
        if (left == null) return;
        if (left <= 0) { BARRIERS.remove(p.getUUID()); return; }
        BARRIERS.put(p.getUUID(), left - 1);
        ServerLevel level = p.serverLevel();
        Vec3 c = p.position().add(0, 1, 0);
        for (Entity e : level.getEntities(p, p.getBoundingBox().inflate(RADIUS), e -> e instanceof Enemy || e instanceof Projectile s && s.getOwner() != p)) {
            Vec3 out = e.position().subtract(p.position());
            if (out.length() > RADIUS + 0.5) continue;
            if (e instanceof Projectile s) { if (s.getDeltaMovement().dot(out) < 0) s.deflect(ProjectileDeflection.REVERSE, p, p, true); }
            else { e.setDeltaMovement(out.normalize().scale(0.7).add(0, 0.15, 0)); e.hurtMarked = true; }
        }
        if (left % 4 == 0) for (int i = 0; i < 26; i++) { // evenly spread points on a sphere
            double y = 1 - 2 * (i + 0.5) / 26, r = Math.sqrt(1 - y * y), a = i * 2.39996 + left * 0.05;
            level.sendParticles(i % 7 == 0 ? VibeMode.PLASMA : VibeMode.ENERGY, c.x + Math.cos(a) * r * RADIUS, c.y + y * RADIUS, c.z + Math.sin(a) * r * RADIUS, 1, 0, 0, 0, 0);
        }
    }

    public static boolean hasBarrier(Player p) { return BARRIERS.containsKey(p.getUUID()); }

    @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { VibeRanged.lore(lines, s, "defense", "shield_block", "shield_barrier"); }
}
