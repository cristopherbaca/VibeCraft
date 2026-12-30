package dev.vibecraft.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

/** Finding players, creatures and registry entries by the names callers use, and changes that players and creatures share. Server thread. */
final class Targets {
    private Targets() {}

    static ServerPlayer player(AgentTask t, JsonObject a) {
        ServerPlayer p = a.has("player") ? t.level.getServer().getPlayerList().getPlayerByName(a.get("player").getAsString()) : t.player();
        if (p == null) throw new ToolException(a.has("player") ? "There is no player " + a.get("player") + " online." : "No player is attached to this request. Name one with 'player'.");
        return p;
    }

    static Entity entity(AgentTask t, String uuid) {
        UUID id;
        try { id = UUID.fromString(uuid); } catch (IllegalArgumentException e) { throw new ToolException("bad_input", "\"" + uuid + "\" is not a UUID. find_entities returns them."); }
        for (var level : t.level.getServer().getAllLevels()) if (level.getEntity(id) instanceof Entity e) return e;
        throw new ToolException("There is no entity " + uuid + " in the loaded part of the world.");
    }

    static <T> Holder<T> holder(AgentTask t, ResourceKey<Registry<T>> registry, String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        var found = key == null ? null : t.level.registryAccess().registryOrThrow(registry).getHolder(key).orElse(null);
        if (found == null) throw new ToolException("bad_input", "There is no " + registry.location().getPath() + " \"" + id + "\". Use search_registry.");
        return found;
    }

    static JsonObject effects() {
        return Schema.array(Schema.object().req("id", Schema.string(), "e.g. minecraft:speed").opt("level", Schema.integer(0, 255), "1 is the weakest; 0 removes the effect. Default 1").opt("seconds", Schema.integer(1, 1_000_000), "Default: forever").build(), 32);
    }

    static JsonObject attributes() {
        return Schema.array(Schema.object().req("id", Schema.string(), "e.g. minecraft:generic.max_health").req("value", Schema.number(-1_000_000, 1_000_000), "New base value").build(), 32);
    }

    /** Effects, attributes and health, in the order that makes a new maximum count. */
    static void apply(AgentTask t, LivingEntity e, JsonObject a) {
        if (a.has("attributes")) for (var x : a.getAsJsonArray("attributes")) {
            JsonObject o = x.getAsJsonObject();
            var instance = e.getAttribute(holder(t, Registries.ATTRIBUTE, o.get("id").getAsString()));
            if (instance == null) throw new ToolException("This creature has no attribute " + o.get("id") + ".");
            instance.setBaseValue(instance.getAttribute().value().sanitizeValue(o.get("value").getAsDouble()));
        }
        if (a.has("effects")) for (var x : a.getAsJsonArray("effects")) {
            JsonObject o = x.getAsJsonObject();
            var effect = holder(t, Registries.MOB_EFFECT, o.get("id").getAsString());
            int level = Json.num(o, "level", 1);
            if (level == 0) e.removeEffect(effect);
            else e.addEffect(new MobEffectInstance(effect, o.has("seconds") ? o.get("seconds").getAsInt() * 20 : MobEffectInstance.INFINITE_DURATION, level - 1));
        }
        if (a.has("health")) e.setHealth((float) Math.min(e.getMaxHealth(), a.get("health").getAsDouble()));
        else if (e.getHealth() > e.getMaxHealth()) e.setHealth(e.getMaxHealth());
    }

    static JsonArray attributes(LivingEntity e) {
        JsonArray out = new JsonArray();
        e.getAttributes().getSyncableAttributes().forEach(i -> out.add(Json.object("id", i.getAttribute().getRegisteredName(), "value", i.getValue(), "base", i.getBaseValue())));
        return out;
    }

    static JsonArray effects(LivingEntity e) {
        JsonArray out = new JsonArray();
        e.getActiveEffects().forEach(x -> out.add(Json.object("id", x.getEffect().getRegisteredName(), "level", x.getAmplifier() + 1, "seconds", x.isInfiniteDuration() ? null : x.getDuration() / 20)));
        return out;
    }
}
