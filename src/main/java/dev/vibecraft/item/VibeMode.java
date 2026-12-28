package dev.vibecraft.item;

import dev.vibecraft.mod.VibeCraft;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** What the armor does: each piece by itself, and Vibe Mode with all four. Everything is decided on the server. */
public final class VibeMode {
    public static final ParticleOptions PLASMA = new DustParticleOptions(new Vector3f(1, 0.16f, 0.25f), 1.2f), ENERGY = new DustParticleOptions(new Vector3f(0.18f, 0.72f, 1), 1.1f);
    private static final Map<UUID, Boolean> ACTIVE = new ConcurrentHashMap<>();

    private VibeMode() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post e) -> { if (!e.getEntity().level().isClientSide) tick(e.getEntity()); });
        NeoForge.EVENT_BUS.addListener(VibeMode::damage);
        // Even /kill and the void. Taking one piece off, or switching Vibe Mode off, makes you mortal again.
        NeoForge.EVENT_BUS.addListener((LivingDeathEvent e) -> {
            if (!isImmune(e.getEntity())) return;
            e.setCanceled(true);
            e.getEntity().setHealth(e.getEntity().getMaxHealth());
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.MobEffectEvent.Applicable e) -> {
            if (isActive(e.getEntity()) && e.getEffectInstance().getEffect().value().getCategory() == MobEffectCategory.HARMFUL) e.setResult(net.neoforged.neoforge.event.entity.living.MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        });
        NeoForge.EVENT_BUS.addListener((LivingKnockBackEvent e) -> { if (isActive(e.getEntity())) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) -> ACTIVE.remove(e.getEntity().getUUID()));
    }

    private static ItemStack head(LivingEntity e) { return e.getItemBySlot(EquipmentSlot.HEAD); }
    private static ItemStack chest(LivingEntity e) { return e.getItemBySlot(EquipmentSlot.CHEST); }
    private static ItemStack legs(LivingEntity e) { return e.getItemBySlot(EquipmentSlot.LEGS); }
    private static ItemStack feet(LivingEntity e) { return e.getItemBySlot(EquipmentSlot.FEET); }

    /** Full set, and not switched off on the chestplate. Works on both sides, so everyone sees the red plasma. */
    public static boolean isActive(LivingEntity e) { return VibeGear.wearsFullSet(e) && Abilities.on(chest(e), "vibe_mode"); }
    public static boolean isImmune(LivingEntity e) { return isActive(e) && GearPolicy.get().fullImmunity && Abilities.on(chest(e), "immunity"); }
    /** The helmet's scanner, for the wearer's own screen. */
    public static String scan(LivingEntity e) { return Abilities.get(head(e), "scan"); }
    public static boolean hud(LivingEntity e) { return Abilities.on(head(e), "hud"); }

    private static void damage(LivingIncomingDamageEvent e) {
        LivingEntity w = e.getEntity();
        var s = e.getSource();
        if (isImmune(w)) { e.setCanceled(true); return; }
        boolean suit = chest(w).is(VibeGear.CHESTPLATE), falls = legs(w).is(VibeGear.LEGGINGS) || feet(w).is(VibeGear.BOOTS);
        if (suit && (s.is(DamageTypeTags.IS_FIRE) || s.is(DamageTypeTags.IS_EXPLOSION)) || falls && s.is(DamageTypeTags.IS_FALL) || head(w).is(VibeGear.HELMET) && s.is(DamageTypeTags.IS_DROWNING)) { e.setCanceled(true); return; }
        if (s.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        if (isActive(w)) e.setAmount(e.getAmount() * 0.1f);
        else if (suit) e.setAmount(e.getAmount() * 0.4f);
    }

    private record Bonus(String id, Holder<Attribute> attribute, double amount, Predicate<Player> when) {}
    private static final List<Bonus> BONUSES = List.of(
            new Bonus("suit_flight", NeoForgeMod.CREATIVE_FLIGHT, 1, p -> feet(p).is(VibeGear.BOOTS) && Abilities.on(feet(p), "flight")),
            new Bonus("suit_step", Attributes.STEP_HEIGHT, 1, p -> feet(p).is(VibeGear.BOOTS) && Abilities.on(feet(p), "step")),
            new Bonus("suit_water", Attributes.WATER_MOVEMENT_EFFICIENCY, 1, p -> feet(p).is(VibeGear.BOOTS)),
            new Bonus("suit_boots_speed", Attributes.MOVEMENT_SPEED, 0.03, p -> feet(p).is(VibeGear.BOOTS) && Abilities.on(feet(p), "speed")),
            new Bonus("suit_legs_speed", Attributes.MOVEMENT_SPEED, 0.03, p -> legs(p).is(VibeGear.LEGGINGS) && !Abilities.get(legs(p), "speed").equals("off")),
            new Bonus("suit_fast", Attributes.MOVEMENT_SPEED, 0.12, p -> legs(p).is(VibeGear.LEGGINGS) && Abilities.get(legs(p), "speed").equals("fast")),
            // Not the Haste effect: that also shortens the arm swing until it cannot be seen.
            new Bonus("suit_haste", Attributes.BLOCK_BREAK_SPEED, 1, p -> legs(p).is(VibeGear.LEGGINGS) && Abilities.on(legs(p), "haste")),
            new Bonus("suit_jump", Attributes.JUMP_STRENGTH, 0.12, p -> legs(p).is(VibeGear.LEGGINGS) && Abilities.on(legs(p), "jump")),
            new Bonus("suit_knockback", Attributes.KNOCKBACK_RESISTANCE, 1, p -> chest(p).is(VibeGear.CHESTPLATE)),
            new Bonus("suit_blast", Attributes.EXPLOSION_KNOCKBACK_RESISTANCE, 1, p -> chest(p).is(VibeGear.CHESTPLATE)),
            new Bonus("full_set", Attributes.MAX_HEALTH, 80, VibeMode::isActive),
            new Bonus("full_set", Attributes.MOVEMENT_SPEED, 0.04, VibeMode::isActive));

    public static void tick(Player p) {
        for (Bonus b : BONUSES) {
            var a = p.getAttribute(b.attribute);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, b.id);
            boolean want = b.when.test(p);
            if (a == null || a.hasModifier(id) == want) continue;
            if (want) a.addTransientModifier(new AttributeModifier(id, b.amount, AttributeModifier.Operation.ADD_VALUE));
            else a.removeModifier(id);
        }
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        boolean active = isActive(p);
        Boolean before = ACTIVE.put(p.getUUID(), active);
        if (before != null && before != active) show(p, active);
        if (active && p.level() instanceof ServerLevel level) aura(level, p);
        if (p.tickCount % 20 != 0) return;
        if (head(p).is(VibeGear.HELMET)) {
            if (Abilities.on(head(p), "night_vision")) effect(p, MobEffects.NIGHT_VISION, 0);
            effect(p, MobEffects.WATER_BREATHING, 0);
        }
        if (chest(p).is(VibeGear.CHESTPLATE)) {
            effect(p, MobEffects.FIRE_RESISTANCE, 0);
            p.clearFire();
            if (!active) p.heal(2);
        }
        if (!active) return;
        p.setHealth(p.getMaxHealth());
        p.getActiveEffects().stream().map(MobEffectInstance::getEffect).filter(x -> x.value().getCategory() == MobEffectCategory.HARMFUL).toList().forEach(p::removeEffect);
        if (Abilities.on(chest(p), "food")) p.getFoodData().eat(20, 1);
    }

    private static void effect(Player p, Holder<MobEffect> e, int level) { p.addEffect(new MobEffectInstance(e, 300, level, true, false, false)); }

    /** The moment Vibe Mode starts or ends. */
    private static void show(Player p, boolean on) {
        if (!(p.level() instanceof ServerLevel level)) return;
        for (int i = 0; i < 72; i++) {
            double a = Math.PI * 2 * i / 24, up = i / 24 * 0.8 + 0.2, r = on ? 1.1 : 0.7;
            level.sendParticles(on ? i % 3 == 0 ? PLASMA : ENERGY : ParticleTypes.SMOKE, p.getX() + Math.cos(a) * r, p.getY() + up, p.getZ() + Math.sin(a) * r, 1, 0, 0.05, 0, 0);
        }
        if (on) level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1, p.getZ(), 60, 0.4, 0.8, 0.4, 0.6);
        level.playSound(null, p.blockPosition(), (on ? VibeSounds.MODE_ON : VibeSounds.MODE_OFF).get(), SoundSource.PLAYERS, 1, 1);
        p.displayClientMessage(Component.translatable(on ? "message.vibecraft.mode_on" : "message.vibecraft.mode_off").withStyle(on ? ChatFormatting.RED : ChatFormatting.GRAY, ChatFormatting.BOLD), true);
    }

    /** Sent to the others only, so it never covers the wearer's own view; their game draws a trail in third person. */
    private static void aura(ServerLevel level, Player p) {
        if (!Abilities.on(chest(p), "aura")) return;
        boolean flying = p.getAbilities().flying;
        if (p.tickCount % (flying ? 2 : 6) != 0) return;
        for (ServerPlayer other : level.players()) if (other != p) level.sendParticles(other, trail(p), false, p.getX(), p.getY() + (flying ? 0.2 : 0.9), p.getZ(), 2, 0.35, flying ? 0.1 : 0.5, 0.35, 0.01);
    }

    public static ParticleOptions trail(Player p) { return p.tickCount % 12 == 0 ? PLASMA : p.tickCount % 4 == 0 ? ParticleTypes.ELECTRIC_SPARK : ENERGY; }
}
