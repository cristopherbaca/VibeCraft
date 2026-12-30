package dev.vibecraft.runtime;

import com.google.gson.JsonObject;
import dev.vibecraft.tool.Json;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Rules that change what the game does while it does it. They are data, not code: a factor or a stop, applied on the server
 * thread within the event itself. That is why they are the only behavior that can prevent something.
 */
public final class Mechanics {
    /** @param factor 0 prevents it, 1 changes nothing */
    public record Rule(String id, String mechanic, JsonObject match, double factor) {}

    /** Mechanic to the fields a rule can match. */
    public static final Map<String, String> NAMES = new TreeMap<>(Map.of("damage", "entity, player, damage_type, attacker, attacker_player", "healing", "entity, player", "fall_damage", "entity, player", "knockback", "entity, player",
            "experience", "entity, attacker_player", "drops", "entity, attacker_player", "natural_spawn", "entity (only a factor of 0)", "block_break", "player, block (only a factor of 0)", "item_use", "player, item (only a factor of 0)"));

    /** Empty while AI control is off or no world is running. */
    static volatile List<Rule> active = List.of();

    private Mechanics() {}

    private static double factor(String mechanic, Entity entity, java.util.function.Supplier<JsonObject> more) {
        List<Rule> rules = active;
        if (rules.isEmpty() || entity != null && entity.level().isClientSide()) return 1;
        double f = 1;
        JsonObject data = null;
        for (Rule r : rules) {
            if (!r.mechanic.equals(mechanic)) continue;
            if (data == null) {
                data = Json.object("entity", GameEvents.id(entity), "player", entity instanceof Player p ? p.getGameProfile().getName() : null);
                for (var e : more.get().entrySet()) data.add(e.getKey(), e.getValue());
            }
            if (GameEvents.matches(r.match, data)) f *= r.factor;
        }
        return f;
    }

    private static JsonObject by(Entity attacker) { return Json.object("attacker", GameEvents.id(attacker), "attacker_player", attacker instanceof Player p ? p.getGameProfile().getName() : null); }

    /** Once, when the game starts. */
    public static void listen() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((LivingIncomingDamageEvent e) -> {
            double f = factor("damage", e.getEntity(), () -> { JsonObject o = by(e.getSource().getEntity()); o.addProperty("damage_type", e.getSource().type().msgId()); return o; });
            if (f == 0) e.setCanceled(true); else if (f != 1) e.setAmount((float) (e.getAmount() * f));
        });
        bus.addListener((LivingHealEvent e) -> { double f = factor("healing", e.getEntity(), JsonObject::new); if (f == 0) e.setCanceled(true); else e.setAmount((float) (e.getAmount() * f)); });
        bus.addListener((LivingFallEvent e) -> { double f = factor("fall_damage", e.getEntity(), JsonObject::new); if (f != 1) e.setDamageMultiplier((float) (e.getDamageMultiplier() * f)); });
        bus.addListener((LivingKnockBackEvent e) -> { double f = factor("knockback", e.getEntity(), JsonObject::new); if (f != 1) e.setStrength((float) (e.getStrength() * f)); });
        bus.addListener((LivingExperienceDropEvent e) -> { double f = factor("experience", e.getEntity(), () -> by(e.getAttackingPlayer())); if (f != 1) e.setDroppedExperience((int) Math.min(100_000, Math.round(e.getDroppedExperience() * f))); });
        bus.addListener((LivingDropsEvent e) -> {
            double f = factor("drops", e.getEntity(), () -> by(e.getSource().getEntity()));
            if (f == 1) return;
            e.getDrops().forEach(d -> d.getItem().setCount((int) Math.min(d.getItem().getMaxStackSize(), Math.round(d.getItem().getCount() * f))));
            e.getDrops().removeIf(d -> d.getItem().isEmpty());
        });
        bus.addListener((FinalizeSpawnEvent e) -> { if (e.getSpawnType() == net.minecraft.world.entity.MobSpawnType.NATURAL && factor("natural_spawn", e.getEntity(), JsonObject::new) == 0) e.setSpawnCancelled(true); });
        bus.addListener((BlockEvent.BreakEvent e) -> { if (factor("block_break", e.getPlayer(), () -> Json.object("block", BuiltInRegistries.BLOCK.getKey(e.getState().getBlock()))) == 0) e.setCanceled(true); });
        bus.addListener((PlayerInteractEvent.RightClickItem e) -> { if (factor("item_use", e.getEntity(), () -> Json.object("item", GameEvents.id(e.getItemStack()))) == 0) e.setCanceled(true); });
    }
}
