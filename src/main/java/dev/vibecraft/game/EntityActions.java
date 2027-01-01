package dev.vibecraft.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.EventHooks;

import java.util.ArrayList;
import java.util.List;

/** Creatures and other entities. Finding them is find_entities. */
public final class EntityActions {
    private static final int REMOVE_WITHOUT_ASKING = 50, MAX_NAME = 100;
    /** A little faster than a creature strolls by itself. */
    private static final double WALKING_SPEED = 1.1;

    private EntityActions() {}

    public static void register(ActionRegistry actions) {
        actions.in("entity", Permission.READ).add("inspect_entity", "Everything about one entity: health, attributes, effects, equipment, target, behavior and what its own AI is doing.",
                Schema.object().req("uuid", Schema.string(), "From find_entities"), (t, a) -> t.onServer(() -> state(Targets.entity(t, a.get("uuid").getAsString())))).returns("{uuid, type, at, health, attributes, effects, equipment, behavior, active_goals, ...}");
        ActionRegistry.Group entities = actions.in("entity", Permission.ENTITIES);
        entities.add("spawn_entities", "Spawns creatures or other entities at a position. /vibe undo removes them.",
                changes(Schema.object().req("type", Schema.string(), "e.g. minecraft:cow").req("at", Schema.pos(), "").opt("count", Schema.integer(1, 64), "Default 1")), (t, a) -> t.onServer(() -> spawn(t, a)))
                .returns("{spawned: [uuid]}");
        entities.add("modify_entity", "Changes one entity. Only what you give is changed. For players use modify_player.",
                changes(Schema.object().req("uuid", Schema.string(), "")
                        .opt("walk_to", Schema.pos(), "Sends a creature there once")
                        .opt("teleport_to", Schema.pos(), "")
                        .opt("attack", Schema.string(), "UUID of the target")),
                (t, a) -> t.onServer(() -> {
                    Entity e = Targets.entity(t, a.get("uuid").getAsString());
                    if (e instanceof Player) throw new ToolException("bad_input", "Use modify_player for players.");
                    change(t, e, a);
                    return state(e);
                })).returns("the entity afterwards, as inspect_entity does");
        entities.add("remove_entities", "Removes entities without drops or death. Players are never removed. Asks the player before removing pets, named creatures or more than " + REMOVE_WITHOUT_ASKING + ".",
                Schema.object().opt("uuids", Schema.array(Schema.string(), 256), "Either these").opt("type", Schema.string(), "or all of a type").opt("radius", Schema.integer(1, 256), "around the player, default 32"), EntityActions::remove, Trait.DESTRUCTIVE)
                .returns("{removed}");
    }

    private static Schema changes(Schema s) {
        return s.opt("name", Schema.string(), "Shown above it; empty removes the name")
                .opt("health", Schema.number(1, 1_000_000), "")
                .opt("attributes", Targets.attributes(), "")
                .opt("effects", Targets.effects(), "")
                .opt("equipment", Schema.array(Schema.object().req("slot", Schema.oneOf("mainhand", "offhand", "head", "chest", "legs", "feet"), "").req("id", Schema.string(), "Item").build(), 6), "")
                .opt("behavior", Schema.oneOf(EntityBehaviors.NAMES), "On top of its own AI: stay, follow a player, guard (attack monsters), hostile (attack players), timid (avoid players). Creatures with a schedule, such as villagers, follow it only loosely")
                .opt("follow_player", Schema.string(), "For follow; default the player you talk to")
                .opt("ai", Schema.bool(), "false freezes a creature")
                .opt("glowing", Schema.bool(), "")
                .opt("silent", Schema.bool(), "")
                .opt("invulnerable", Schema.bool(), "")
                .opt("gravity", Schema.bool(), "")
                .opt("persistent", Schema.bool(), "Never despawns");
    }

    private static JsonObject spawn(AgentTask t, JsonObject a) {
        EntityType<?> type = EntityType.byString(a.get("type").getAsString()).orElseThrow(() -> new ToolException("bad_input", "There is no entity type " + a.get("type") + ". Use search_registry."));
        if (!type.canSummon()) throw new ToolException("This entity cannot be spawned.");
        BlockPos at = Json.pos(a, "at");
        t.checkBuild(at);
        List<Entity> made = new ArrayList<>();
        for (int i = 0; i < Json.num(a, "count", 1); i++) {
            Entity e = type.create(t.level);
            if (e == null) throw new ToolException("The game refused to create this entity.");
            e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, t.level.random.nextFloat() * 360, 0);
            if (e instanceof Mob m) EventHooks.finalizeMobSpawn(m, t.level, t.level.getCurrentDifficultyAt(at), MobSpawnType.COMMAND, null);
            change(t, e, a); // before it joins, so a mistake leaves nothing behind
            made.add(e);
        }
        JsonArray ids = new JsonArray();
        for (Entity e : made) if (t.level.addFreshEntity(e)) {
            t.history.spawned(e);
            ids.add(e.getStringUUID());
        }
        if (ids.isEmpty()) throw new ToolException("The game refused to spawn this here, for example because of peaceful difficulty.");
        return Json.object("spawned", ids);
    }

    private static void change(AgentTask t, Entity e, JsonObject a) {
        requireCreature(a, e instanceof LivingEntity, "health", "attributes", "effects", "equipment");
        requireCreature(a, e instanceof Mob, "behavior", "ai", "persistent", "walk_to", "attack");
        if (e instanceof LivingEntity l) {
            Targets.apply(t, l, a);
            if (a.has("equipment")) for (JsonElement x : a.getAsJsonArray("equipment")) {
                JsonObject piece = x.getAsJsonObject();
                l.setItemSlot(EquipmentSlot.byName(piece.get("slot").getAsString()), PlayerActions.item(piece));
            }
        }
        if (a.has("name")) {
            String n = a.get("name").getAsString();
            e.setCustomName(n.isEmpty() ? null : Component.literal(n.length() > MAX_NAME ? n.substring(0, MAX_NAME) : n));
        }
        if (a.has("glowing")) e.setGlowingTag(Json.flag(a, "glowing"));
        if (a.has("silent")) e.setSilent(Json.flag(a, "silent"));
        if (a.has("invulnerable")) e.setInvulnerable(Json.flag(a, "invulnerable"));
        if (a.has("gravity")) e.setNoGravity(!Json.flag(a, "gravity"));
        if (a.has("teleport_to")) {
            BlockPos p = Json.pos(a, "teleport_to");
            t.checkBuild(p);
            e.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
        }
        if (e instanceof Mob m) direct(t, m, a);
    }

    private static void requireCreature(JsonObject a, boolean is, String... fields) {
        if (!is) for (String f : fields) if (a.has(f)) throw new ToolException("bad_input", "Only creatures have " + f + ".");
    }

    /** What a creature does. */
    private static void direct(AgentTask t, Mob m, JsonObject a) {
        if (a.has("ai")) m.setNoAi(!Json.flag(a, "ai"));
        if (Json.flag(a, "persistent")) m.setPersistenceRequired();
        if (a.has("behavior")) {
            String behavior = a.get("behavior").getAsString();
            Player leader = behavior.equals("follow") ? Targets.player(t, a.has("follow_player") ? Json.object("player", a.get("follow_player")) : new JsonObject()) : null;
            EntityBehaviors.set(m, behavior, leader == null ? null : leader.getUUID());
        }
        if (a.has("walk_to")) {
            BlockPos p = Json.pos(a, "walk_to");
            if (!m.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, WALKING_SPEED)) throw new ToolException("It finds no way to " + p.toShortString() + ".");
        }
        if (a.has("attack")) {
            if (!(Targets.entity(t, a.get("attack").getAsString()) instanceof LivingEntity target)) throw new ToolException("bad_input", "Only creatures can be attacked.");
            m.setTarget(target);
        }
    }

    private static JsonObject state(Entity e) {
        JsonObject o = Json.object("uuid", e.getUUID(), "type", EntityType.getKey(e.getType()), "at", e.blockPosition(), "dimension", e.level().dimension().location(),
                "name", e.hasCustomName() ? e.getCustomName().getString() : null, "glowing", e.hasGlowingTag(), "silent", e.isSilent(), "invulnerable", e.isInvulnerable(), "gravity", !e.isNoGravity());
        if (!(e instanceof LivingEntity l)) return o;
        o.addProperty("health", l.getHealth());
        o.addProperty("max_health", l.getMaxHealth());
        o.add("attributes", Targets.attributes(l));
        o.add("effects", Targets.effects(l));
        JsonObject worn = new JsonObject();
        for (EquipmentSlot s : EquipmentSlot.values()) if (!l.getItemBySlot(s).isEmpty()) worn.addProperty(s.getName(), BuiltInRegistries.ITEM.getKey(l.getItemBySlot(s).getItem()).toString());
        o.add("equipment", worn);
        if (!(l instanceof Mob m)) return o;
        o.addProperty("ai", !m.isNoAi());
        o.addProperty("behavior", EntityBehaviors.get(m));
        o.addProperty("walking", m.getNavigation().isInProgress());
        if (m.getTarget() != null) o.addProperty("target", m.getTarget().getStringUUID());
        o.add("active_goals", Json.strings(m.goalSelector.getAvailableGoals().stream().filter(g -> g.isRunning()).map(g -> g.getGoal().getClass().getSimpleName()).toList()));
        return o;
    }

    private static JsonObject remove(AgentTask t, JsonObject a) throws InterruptedException {
        if (a.has("uuids") == a.has("type")) throw new ToolException("bad_input", "Give either uuids or type.");
        List<Entity> found = t.onServer(() -> {
            List<Entity> list = new ArrayList<>();
            if (a.has("uuids")) a.getAsJsonArray("uuids").forEach(u -> list.add(Targets.entity(t, u.getAsString())));
            else {
                EntityType<?> type = EntityType.byString(a.get("type").getAsString()).orElseThrow(() -> new ToolException("bad_input", "There is no entity type " + a.get("type") + "."));
                list.addAll(t.level.getEntities((Entity) null, new AABB(t.origin).inflate(Json.num(a, "radius", 32)), e -> e.getType() == type));
            }
            if (list.stream().anyMatch(e -> e instanceof Player)) throw new ToolException("Players cannot be removed.");
            return list;
        });
        long dear = found.stream().filter(e -> e.hasCustomName() || e instanceof TamableAnimal p && p.isTame()).count();
        if (dear > 0 || found.size() > REMOVE_WITHOUT_ASKING) t.confirmKilling("VibeCraft wants to remove " + found.size() + " entities" + (dear > 0 ? ", " + dear + " of them pets or named" : "") + ". Allow it? Answer yes or no.");
        return t.onServer(() -> {
            found.forEach(Entity::discard);
            return Json.object("removed", found.size());
        });
    }
}
