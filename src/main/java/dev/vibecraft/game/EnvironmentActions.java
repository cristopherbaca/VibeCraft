package dev.vibecraft.game;

import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameRules;

import java.util.Map;
import java.util.TreeMap;

/** Time, weather, difficulty, game rules, and short events in the world. */
public final class EnvironmentActions {
    private static final Map<String, Integer> TIMES = Map.of("sunrise", 23000, "day", 1000, "noon", 6000, "sunset", 12000, "night", 13000, "midnight", 18000);

    private EnvironmentActions() {}

    public static void register(ActionRegistry actions) {
        actions.in("environment", Permission.READ).add("get_environment", "Time, weather, difficulty, moon, biome and light at the player, players online, server speed, and all game rules.", Schema.object(), (t, a) -> t.onServer(() -> state(t)))
                .returns("{day, time_of_day, weather, difficulty, biome, light, players, ms_per_tick, game_rules, ...}");
        ActionRegistry.Group env = actions.in("environment", Permission.ENVIRONMENT);
        env.add("set_environment", "Changes time, weather, difficulty and game rules. Only what you give is changed.",
                Schema.object().opt("time", Schema.oneOf(TIMES.keySet().stream().sorted().toArray(String[]::new)), "").opt("time_of_day", Schema.integer(0, 23999), "Instead of time; 0 is morning").opt("weather", Schema.oneOf("clear", "rain", "thunder"), "")
                        .opt("weather_seconds", Schema.integer(1, 1_000_000), "Default 600").opt("difficulty", Schema.oneOf("peaceful", "easy", "normal", "hard"), "").opt("game_rules", Schema.any(), "e.g. {\"doDaylightCycle\": false, \"randomTickSpeed\": 3}"), (t, a) -> t.onServer(() -> change(t, a)))
                .returns("the environment afterwards, as get_environment does");
        env.add("trigger_world_event", "A short event at a place: lightning, an explosion, particles or a sound. An explosion breaks blocks only with break_blocks, and undo cannot bring those back.",
                Schema.object().req("event", Schema.oneOf("lightning", "explosion", "particles", "sound"), "").req("at", Schema.pos(), "").opt("id", Schema.string(), "Particle or sound id").opt("power", Schema.number(0.1, 10), "Explosion size, volume or spread; default 1")
                        .opt("count", Schema.integer(1, 1000), "Particles, default 30").opt("harmless", Schema.bool(), "Lightning without fire and damage").opt("break_blocks", Schema.bool(), ""), (t, a) -> t.onServer(() -> event(t, a)), Trait.DESTRUCTIVE);
    }

    private static JsonObject state(AgentTask t) {
        var l = t.level;
        Map<String, String> rules = new TreeMap<>();
        GameRules.visitGameRuleTypes(new GameRules.GameRuleTypeVisitor() {
            @Override public <T extends GameRules.Value<T>> void visit(GameRules.Key<T> key, GameRules.Type<T> type) { rules.put(key.getId(), l.getGameRules().getRule(key).toString()); }
        });
        JsonObject r = new JsonObject();
        rules.forEach(r::addProperty);
        return Json.object("day", l.getDayTime() / 24000, "time_of_day", l.getDayTime() % 24000, "weather", l.isThundering() ? "thunder" : l.isRaining() ? "rain" : "clear", "difficulty", l.getDifficulty().getKey(), "moon_phase", l.getMoonPhase(), "dimension", l.dimension().location(),
                "biome", l.getBiome(t.origin).getRegisteredName(), "light", l.getMaxLocalRawBrightness(t.origin), "players", l.getServer().getPlayerCount(), "ms_per_tick", l.getServer().getAverageTickTimeNanos() / 1e6, "game_rules", r);
    }

    private static JsonObject change(AgentTask t, JsonObject a) {
        var server = t.level.getServer();
        JsonObject rules = a.has("game_rules") ? a.getAsJsonObject("game_rules") : new JsonObject();
        for (var e : rules.entrySet()) setRule(t, e.getKey(), e.getValue().getAsString());
        if (a.has("time") || a.has("time_of_day")) {
            long now = t.level.getDayTime(), want = a.has("time_of_day") ? a.get("time_of_day").getAsInt() : TIMES.get(a.get("time").getAsString());
            for (var l : server.getAllLevels()) l.setDayTime(now + Math.floorMod(want - now, 24000L)); // forwards, so that days keep counting
        }
        if (a.has("weather")) {
            String w = a.get("weather").getAsString();
            int ticks = Json.num(a, "weather_seconds", 600) * 20;
            // The same switches the /weather command uses; other dimensions follow the overworld.
            server.overworld().setWeatherParameters(w.equals("clear") ? ticks : 0, w.equals("clear") ? 0 : ticks, !w.equals("clear"), w.equals("thunder"));
            server.overworld().setRainLevel(w.equals("clear") ? 0 : 1);
            server.overworld().setThunderLevel(w.equals("thunder") ? 1 : 0);
        }
        if (a.has("difficulty")) server.setDifficulty(Difficulty.byName(a.get("difficulty").getAsString()), true);
        return state(t);
    }

    private static void setRule(AgentTask t, String name, String value) {
        boolean[] found = {false};
        GameRules.visitGameRuleTypes(new GameRules.GameRuleTypeVisitor() {
            @Override public <T extends GameRules.Value<T>> void visit(GameRules.Key<T> key, GameRules.Type<T> type) {
                if (!key.getId().equals(name)) return;
                found[0] = true;
                try {
                    // The command's own argument parser, so that limits and wrong values are treated the same.
                    var context = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
                    context.register(net.minecraft.commands.Commands.literal("r").then(type.createArgument("value").executes(c -> { t.level.getGameRules().getRule(key).setFromArgument(c, "value"); return 1; })));
                    context.execute("r " + value, t.level.getServer().createCommandSourceStack());
                } catch (CommandSyntaxException e) { throw new ToolException("bad_input", "The game rule " + name + " cannot be \"" + value + "\"."); }
            }
        });
        if (!found[0]) throw new ToolException("bad_input", "There is no game rule " + name + ". get_environment lists them.");
    }

    private static JsonObject event(AgentTask t, JsonObject a) {
        BlockPos at = Json.pos(a, "at");
        t.checkBuild(at);
        var c = at.getCenter();
        double power = a.has("power") ? a.get("power").getAsDouble() : 1;
        switch (a.get("event").getAsString()) {
            case "lightning" -> {
                var bolt = EntityType.LIGHTNING_BOLT.create(t.level);
                bolt.moveTo(c);
                bolt.setVisualOnly(Json.flag(a, "harmless"));
                t.level.addFreshEntity(bolt);
            }
            case "explosion" -> t.level.explode(null, c.x, c.y, c.z, (float) power, Json.flag(a, "break_blocks") ? net.minecraft.world.level.Level.ExplosionInteraction.BLOCK : net.minecraft.world.level.Level.ExplosionInteraction.NONE);
            case "sound" -> t.level.playSound(null, at, Targets.holder(t, Registries.SOUND_EVENT, Json.str(a, "id", "")).value(), SoundSource.MASTER, (float) power, 1);
            default -> {
                if (!(Targets.holder(t, Registries.PARTICLE_TYPE, Json.str(a, "id", "")).value() instanceof ParticleOptions p)) throw new ToolException("bad_input", "This particle needs more settings. Use run_commands with particle.");
                t.level.sendParticles(p, c.x, c.y, c.z, Json.num(a, "count", 30), power, power, power, 0.02);
            }
        }
        return Json.object("ok", true);
    }
}
