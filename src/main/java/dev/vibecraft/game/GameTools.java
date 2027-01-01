package dev.vibecraft.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.world.Builder;
import dev.vibecraft.world.WorldTools;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Looking at the player, creatures and registries. Everything here only reads; {@link CommandTools} acts. */
public final class GameTools {
    /** How far the player's view reaches, in blocks. */
    private static final int SIGHT = 100;
    private static final int MAX_ENTITIES = 40, MAX_IDS = 80, TICKS_PER_DAY = 24_000;

    private GameTools() {}

    public static void register(ActionRegistry actions) {
        CommandTools.register(actions);
        ActionRegistry.Group read = actions.in("game", Permission.READ);
        read.add("get_player_status", "The player right now: position, dimension, health, food, level, game mode, effects, worn and carried items, what they look at, plus time, weather and difficulty.",
                Schema.object(), (t, a) -> t.onServer(() -> status(t)));
        read.add("find_entities", "Creatures, items and other entities near the player: totals per type, and the nearest ones with position, health and UUID (usable as a command target).",
                Schema.object().opt("radius", Schema.integer(1, 256), "Default 64").opt("type", Schema.string(), "Entity id, e.g. minecraft:villager"), (t, a) -> t.onServer(() -> entities(t, a)));
        read.add("search_registry", "Finds ids by part of their name, including those from mods. Use it before giving, summoning or locating something you are not sure exists.",
                Schema.object().req("registry", Schema.oneOf("item", "entity_type", "mob_effect", "enchantment", "attribute", "potion", "worldgen/biome", "worldgen/structure", "sound_event", "particle_type", "dimension"), "")
                        .req("query", Schema.string(), "Part of the id; empty for everything"), (t, a) -> t.onServer(() -> search(t, a)));
        read.add("wait", "Lets the game run for a while, for example before checking a result. 20 ticks are one second.", Schema.object().req("ticks", Schema.integer(1, 1200), ""), (t, a) -> {
            t.sleepTicks(a.get("ticks").getAsInt());
            return Json.object("ok", true);
        });
    }

    private static JsonElement status(AgentTask t) {
        ServerPlayer p = t.player();
        if (p == null) throw new ToolException("No player is attached to this request.");
        ServerLevel level = p.serverLevel();
        JsonArray effects = new JsonArray();
        p.getActiveEffects().forEach(e -> effects.add(e.getEffect().getRegisteredName() + " " + (e.getAmplifier() + 1) + (e.isInfiniteDuration() ? "" : " for " + e.getDuration() / 20 + "s")));
        return Json.object("name", p.getGameProfile().getName(), "position", p.blockPosition(), "facing", p.getDirection().getName(),
                "dimension", level.dimension().location(), "biome", level.getBiome(p.blockPosition()).getRegisteredName(), "looking_at", lookingAt(p),
                "game_mode", p.gameMode.getGameModeForPlayer().getName(), "health", p.getHealth(), "max_health", p.getMaxHealth(), "food", p.getFoodData().getFoodLevel(), "xp_level", p.experienceLevel,
                "effects", effects, "equipment", worn(p), "items", carried(p.getInventory()),
                "day", level.getDayTime() / TICKS_PER_DAY, "time_of_day", level.getDayTime() % TICKS_PER_DAY, "weather", level.isThundering() ? "thunder" : level.isRaining() ? "rain" : "clear",
                "difficulty", level.getDifficulty().getKey());
    }

    private static String lookingAt(ServerPlayer p) {
        if (!(p.pick(SIGHT, 1, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        return Builder.name(p.level().getBlockState(hit.getBlockPos())) + " at " + hit.getBlockPos().toShortString();
    }

    private static JsonObject worn(ServerPlayer p) {
        JsonObject worn = new JsonObject();
        for (EquipmentSlot s : EquipmentSlot.values()) if (!p.getItemBySlot(s).isEmpty()) worn.addProperty(s.getName(), describe(p.getItemBySlot(s)));
        return worn;
    }

    /** With the slots as the /item command calls them. */
    private static JsonArray carried(Inventory inventory) {
        JsonArray items = new JsonArray();
        int hotbar = Inventory.getSelectionSize();
        for (int i = 0; i < inventory.items.size(); i++) {
            ItemStack s = inventory.getItem(i);
            if (!s.isEmpty()) items.add((i < hotbar ? "hotbar." + i : "inventory." + (i - hotbar)) + ": " + describe(s));
        }
        return items;
    }

    private static String describe(ItemStack s) { return s.getCount() + " " + BuiltInRegistries.ITEM.getKey(s.getItem()) + (s.isEnchanted() ? " (enchanted)" : ""); }

    private static JsonElement entities(AgentTask t, JsonObject a) {
        int radius = Json.num(a, "radius", 64);
        ServerPlayer p = t.player();
        Vec3 from = p == null ? Vec3.atCenterOf(t.origin) : p.position();
        ServerLevel level = p == null ? t.level : p.serverLevel();
        EntityType<?> only = a.has("type") ? EntityType.byString(a.get("type").getAsString()).orElseThrow(() -> new ToolException("There is no entity type " + a.get("type") + ". Use search_registry.")) : null;
        List<Entity> found = level.getEntities(p, new AABB(from, from).inflate(radius), e -> only == null || e.getType() == only).stream().sorted(Comparator.comparingDouble(e -> e.distanceToSqr(from))).toList();
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (Entity e : found) totals.merge(EntityType.getKey(e.getType()).toString(), 1, Integer::sum);
        JsonArray nearest = new JsonArray();
        found.stream().limit(MAX_ENTITIES).forEach(e -> nearest.add(Json.object("type", EntityType.getKey(e.getType()), "at", e.blockPosition(), "distance", Math.sqrt(e.distanceToSqr(from)),
                "health", e instanceof LivingEntity l ? l.getHealth() : null, "name", e.hasCustomName() || e instanceof Player ? e.getName().getString() : null,
                "tame", e instanceof TamableAnimal pet && pet.isTame() ? true : null, "uuid", e.getStringUUID())));
        return Json.object("totals", WorldTools.counts(totals), "nearest", nearest);
    }

    private static JsonElement search(AgentTask t, JsonObject a) {
        String registry = a.get("registry").getAsString(), query = a.get("query").getAsString().strip().toLowerCase(Locale.ROOT).replace(' ', '_');
        List<String> all;
        if (registry.equals("dimension")) all = t.level.getServer().levelKeys().stream().map(k -> k.location().toString()).toList();
        else {
            ResourceKey<Registry<Object>> key = ResourceKey.createRegistryKey(ResourceLocation.withDefaultNamespace(registry));
            all = t.level.registryAccess().registryOrThrow(key).keySet().stream().map(ResourceLocation::toString).toList();
        }
        List<String> hits = all.stream().filter(id -> id.contains(query) || registry.equals("item") && named(id).contains(query)).sorted(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder())).toList();
        return Json.object("found", hits.size(), "ids", Json.strings(hits.stream().limit(MAX_IDS).toList()));
    }

    private static String named(String item) {
        Item i = BuiltInRegistries.ITEM.get(ResourceLocation.parse(item));
        return i.getDescription().getString().toLowerCase(Locale.ROOT).replace(' ', '_');
    }
}
