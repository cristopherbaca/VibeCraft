package dev.vibecraft.runtime;

import com.google.gson.JsonObject;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.world.Builder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What happens in the game, as plain data for scripts and automations. They hear about it afterwards and on their own thread,
 * so they can react but not prevent; preventing is what {@link Mechanics} is for.
 */
public final class GameEvents {
    /** @param data everything the listener gets to see. Never a game object. */
    public record Happened(String name, ServerLevel level, BlockPos pos, ServerPlayer player, JsonObject data) {}

    /** Event name to the fields it carries, besides dimension and pos. */
    public static final Map<String, String> NAMES = new TreeMap<>(Map.ofEntries(
            Map.entry("player_join", "player"), Map.entry("player_leave", "player"), Map.entry("player_respawn", "player"), Map.entry("player_chat", "player, text"),
            Map.entry("player_change_dimension", "player, from, to"), Map.entry("block_break", "player, block"), Map.entry("block_place", "player, block"),
            Map.entry("block_use", "player, block, item"), Map.entry("item_use", "player, item"), Map.entry("item_pickup", "player, item, count"),
            Map.entry("entity_hurt", "entity, uuid, player (if the victim is one), amount, damage_type, attacker, attacker_uuid, attacker_player"),
            Map.entry("entity_death", "entity, uuid, player (if the victim is one), damage_type, attacker, attacker_uuid, attacker_player"),
            Map.entry("entity_spawn", "entity, uuid"), Map.entry("advancement", "player, advancement")));

    private static final Map<String, List<Consumer<Happened>>> LISTENERS = new java.util.concurrent.ConcurrentHashMap<>();

    private GameEvents() {}

    /** @return removes the listener again */
    public static Runnable on(String event, Consumer<Happened> listener) {
        if (!NAMES.containsKey(event)) throw new ToolException("bad_input", "There is no event " + event + ". Available: " + NAMES.keySet());
        var list = LISTENERS.computeIfAbsent(event, k -> new CopyOnWriteArrayList<>());
        list.add(listener);
        return () -> list.remove(listener);
    }

    /** True when every field of the filter has that value; "zombie" also matches "minecraft:zombie". */
    public static boolean matches(JsonObject filter, JsonObject data) {
        if (filter != null) for (var f : filter.entrySet()) {
            var is = data.get(f.getKey());
            if (is == null || !is.equals(f.getValue()) && !(is.isJsonPrimitive() && f.getValue().isJsonPrimitive() && is.getAsString().equals("minecraft:" + f.getValue().getAsString()))) return false;
        }
        return true;
    }

    private static void fire(String name, Entity where, BlockPos pos, Player player, Supplier<JsonObject> more) {
        var list = LISTENERS.get(name);
        if (list == null || list.isEmpty() || !(where.level() instanceof ServerLevel level) || player instanceof FakePlayer) return;
        JsonObject data = Json.object("player", player == null ? null : player.getGameProfile().getName(), "dimension", level.dimension().location(), "pos", pos);
        more.get().entrySet().forEach(e -> data.add(e.getKey(), e.getValue()));
        Happened h = new Happened(name, level, pos.immutable(), player instanceof ServerPlayer p ? p : null, data);
        for (var l : list) try { l.accept(h); } catch (RuntimeException e) { VibeCraft.LOGGER.error("A listener for {} failed", name, e); }
    }

    static String id(Entity e) { return e == null ? null : EntityType.getKey(e.getType()).toString(); }
    static String id(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }

    private static void hurt(String name, LivingEntity victim, net.minecraft.world.damagesource.DamageSource source, Float amount) {
        Entity by = source.getEntity();
        fire(name, victim, victim.blockPosition(), victim instanceof Player p ? p : null, () -> Json.object("entity", id(victim), "uuid", victim.getUUID(), "amount", amount, "damage_type", source.type().msgId(),
                "attacker", id(by), "attacker_uuid", by == null ? null : by.getUUID(), "attacker_player", by instanceof Player p ? p.getGameProfile().getName() : null));
    }

    private static void player(String name, PlayerEvent e) { fire(name, e.getEntity(), e.getEntity().blockPosition(), e.getEntity(), JsonObject::new); }

    /** Once, when the game starts. Without listeners all of this costs one look into a map. */
    public static void listen() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> player("player_join", e));
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> player("player_leave", e));
        bus.addListener((PlayerEvent.PlayerRespawnEvent e) -> player("player_respawn", e));
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> fire("player_change_dimension", e.getEntity(), e.getEntity().blockPosition(), e.getEntity(), () -> Json.object("from", e.getFrom().location(), "to", e.getTo().location())));
        bus.addListener(EventPriority.LOWEST, (ServerChatEvent e) -> fire("player_chat", e.getPlayer(), e.getPlayer().blockPosition(), e.getPlayer(), () -> Json.object("text", e.getRawText())));
        bus.addListener(EventPriority.LOWEST, (BlockEvent.BreakEvent e) -> fire("block_break", e.getPlayer(), e.getPos(), e.getPlayer(), () -> Json.object("block", BuiltInRegistries.BLOCK.getKey(e.getState().getBlock()), "state", Builder.name(e.getState()))));
        bus.addListener(EventPriority.LOWEST, (BlockEvent.EntityPlaceEvent e) -> { if (e.getEntity() instanceof Player p) fire("block_place", p, e.getPos(), p, () -> Json.object("block", BuiltInRegistries.BLOCK.getKey(e.getPlacedBlock().getBlock()), "state", Builder.name(e.getPlacedBlock()))); });
        bus.addListener(EventPriority.LOWEST, (PlayerInteractEvent.RightClickBlock e) -> { if (e.getHand() == InteractionHand.MAIN_HAND) fire("block_use", e.getEntity(), e.getPos(), e.getEntity(), () -> Json.object("block", BuiltInRegistries.BLOCK.getKey(e.getLevel().getBlockState(e.getPos()).getBlock()), "item", id(e.getItemStack()))); });
        bus.addListener(EventPriority.LOWEST, (PlayerInteractEvent.RightClickItem e) -> fire("item_use", e.getEntity(), e.getEntity().blockPosition(), e.getEntity(), () -> Json.object("item", id(e.getItemStack()))));
        bus.addListener((ItemEntityPickupEvent.Post e) -> fire("item_pickup", e.getPlayer(), e.getPlayer().blockPosition(), e.getPlayer(), () -> Json.object("item", id(e.getOriginalStack()), "count", e.getOriginalStack().getCount() - e.getCurrentStack().getCount())));
        bus.addListener((LivingDamageEvent.Post e) -> hurt("entity_hurt", e.getEntity(), e.getSource(), e.getNewDamage()));
        bus.addListener(EventPriority.LOWEST, (LivingDeathEvent e) -> hurt("entity_death", e.getEntity(), e.getSource(), null));
        bus.addListener(EventPriority.LOWEST, (EntityJoinLevelEvent e) -> { if (e.getEntity() instanceof LivingEntity l && !(l instanceof Player) && !e.loadedFromDisk()) fire("entity_spawn", l, l.blockPosition(), null, () -> Json.object("entity", id(l), "uuid", l.getUUID())); });
        bus.addListener((AdvancementEvent.AdvancementEarnEvent e) -> { if (e.getAdvancement().value().display().isPresent()) fire("advancement", e.getEntity(), e.getEntity().blockPosition(), e.getEntity(), () -> Json.object("advancement", e.getAdvancement().id())); });
    }
}
