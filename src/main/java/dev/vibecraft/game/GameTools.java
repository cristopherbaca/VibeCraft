package dev.vibecraft.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.world.Builder;
import dev.vibecraft.world.WorldTools;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Everything that is not building: the game's own commands, and looking at players, creatures and registries. */
public final class GameTools {
    /** What a command block may do. Bans, operators, saving and stopping the server need more. */
    private static final int PERMISSION = 2;
    private static final Set<String> ADMIN = Set.of("op", "deop", "ban", "ban-ip", "pardon", "pardon-ip", "banlist", "kick", "whitelist", "stop", "save-all", "save-on", "save-off", "publish",
            "setidletimeout", "transfer", "debug", "jfr", "perf");
    private static final Set<String> BLOCKS = Set.of("setblock", "fill", "clone"), CHANGES_CONTENTS = Set.of("data", "item", "loot");
    private static final int MAX_BOX = 262_144, KILL_WITHOUT_ASKING = 50, MAX_OUTPUT = 4000;

    /** Server thread only: set while the AI's own command runs. */
    private static boolean running;
    private static AgentTask summoning;

    private GameTools() {}

    /** Keeps the AI from operating its own controls, such as answering its own questions. */
    public static boolean isAgentCommand() { return running; }

    /** So that undo can remove what a command summoned. */
    public static void onJoin(EntityJoinLevelEvent e) {
        if (summoning != null && e.getLevel() == summoning.level && !e.loadedFromDisk() && !(e.getEntity() instanceof Player)) summoning.history.spawned(e.getEntity());
    }

    public static void register(ActionRegistry actions) {
        ActionRegistry.Group read = actions.in("game", Permission.READ);
        actions.in("game", Permission.COMMANDS).add("run_commands", "Runs Minecraft commands in order, as the player and from the player's position (@s, ~ ~ ~ and ^ ^ ^ work), even in survival worlds without cheats. Returns each command's output. "
                        + "This is how you do everything that is not building: give, tp, summon, effect, enchant, gamemode, time, weather, gamerule, difficulty, xp, attribute, item, data, locate, place, "
                        + "function, scoreboard, bossbar, title, particle, playsound, and the commands of installed mods. Server administration is not available. Check unfamiliar syntax with get_command_help.",
                Schema.object().req("commands", Schema.array(Schema.string(), 50), "The leading / is optional"), GameTools::run, Trait.GUARDS_ITSELF, Trait.DESTRUCTIVE);
        read.add("get_command_help", "Exact syntax of a command in this game, including commands from mods. Without 'command': the names of all commands.",
                Schema.object().opt("command", Schema.string(), "e.g. \"effect\" or \"effect give\""), GameTools::help);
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

    // Commands

    /** What has to happen before a command may run. */
    private record Check(List<BlockPos> touches, int lost, String question, boolean readOnly, boolean summons) {}

    private static JsonElement run(AgentTask t, JsonObject a) throws InterruptedException {
        JsonArray results = new JsonArray();
        for (JsonElement e : a.getAsJsonArray("commands")) {
            if (t.isCancelled()) throw new InterruptedException();
            String typed = e.getAsString().strip(), command = typed.startsWith("/") ? typed.substring(1).strip() : typed;
            try {
                Check check = t.onServer(() -> check(t, command));
                t.confirmDestruction(check.lost);
                if (check.question != null) t.confirmKilling(check.question);
                results.add(t.onServer(() -> execute(t, command, check)));
            } catch (ToolException refused) {
                results.add(Json.object("command", command, "ok", false, "output", refused.getMessage()));
            }
        }
        return Json.object("results", results);
    }

    private static String root(CommandContextBuilder<?> c) { return c.getNodes().isEmpty() ? "" : c.getNodes().getFirst().getNode().getName(); }

    private static Check check(AgentTask t, String command) {
        String first = command.split("\\s", 2)[0].toLowerCase(Locale.ROOT);
        if (first.isEmpty()) throw new ToolException("The command is empty.");
        if (ADMIN.contains(first)) throw new ToolException("Server administration is not available to you.");
        if (dev.vibecraft.command.ClaudeCommand.NAMES.contains(first)) throw new ToolException("/" + first + " is for the player, not for you.");
        boolean reads = Set.of("locate", "list", "seed").contains(first) || command.matches("(data get|time query|gamerule \\S+$).*");
        if (t.readOnly && !reads) throw new ToolException("This is an inspection. Nothing may be changed.");

        CommandSourceStack source = source(t, first, CommandSource.NULL);
        CommandContextBuilder<CommandSourceStack> top = parse(t, source, command).getContext();
        boolean summons = false, nestedKill = false;
        for (var c = top; c != null; c = c.getChild()) {
            summons |= root(c).equals("summon");
            if (c == top) continue;
            nestedKill |= root(c).equals("kill");
            if (BLOCKS.contains(root(c))) throw new ToolException("Run " + root(c) + " directly, not inside another command, so that it can be undone. Or use the building tools.");
        }

        String question = nestedKill ? "VibeCraft wants to run /" + command + ". Allow it? Answer yes or no." : null;
        List<BlockPos> touches = new ArrayList<>();
        int lost = 0;
        if (first.equals("kill") && top.getArguments().get("targets") instanceof ParsedArgument<?, ?> p && p.getResult() instanceof EntitySelector selector) question = askToKill(t, command, selector, source);
        else if (BLOCKS.contains(first) || CHANGES_CONTENTS.contains(first) && !reads) {
            Map<String, BlockPos> at = new LinkedHashMap<>();
            top.getArguments().forEach((name, arg) -> { if (arg.getResult() instanceof Coordinates c) at.put(name, c.getBlockPos(source)); });
            if (BLOCKS.contains(first) && !at.isEmpty()) {
                if (source.getLevel() != t.level) throw new ToolException("The player is in another dimension now. Blocks there can be changed with their next request.");
                BoundingBox box = target(first, at);
                if (box != null) {
                    if (Json.volume(box) > MAX_BOX) throw new ToolException("That box is too large for a command. Use fill_region or copy_structure.");
                    t.checkBuild(new BlockPos(box.minX(), box.minY(), box.minZ()));
                    t.checkBuild(new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
                    t.checkRead(box);
                    for (BlockPos q : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
                        touches.add(q.immutable());
                        if (!t.level.getBlockState(q).isAir() && !t.history.contains(q)) lost++;
                    }
                    if (first.equals("clone") && command.endsWith(" move")) {
                        BoundingBox from = BoundingBox.fromCorners(at.get("begin"), at.get("end"));
                        for (BlockPos q : BlockPos.betweenClosed(from.minX(), from.minY(), from.minZ(), from.maxX(), from.maxY(), from.maxZ())) touches.add(q.immutable());
                    }
                }
            } else if (source.getLevel() == t.level) at.values().stream().filter(q -> t.level.isInWorldBounds(q) && t.level.isLoaded(q)).forEach(touches::add);
        }
        return new Check(touches, lost, question, reads, summons);
    }

    /** The box a block command overwrites, or null when the command is incomplete and will fail by itself. */
    private static BoundingBox target(String command, Map<String, BlockPos> at) {
        return switch (command) {
            case "setblock" -> at.containsKey("pos") ? new BoundingBox(at.get("pos")) : null;
            case "fill" -> at.containsKey("from") && at.containsKey("to") ? BoundingBox.fromCorners(at.get("from"), at.get("to")) : null;
            default -> {
                if (!at.containsKey("begin") || !at.containsKey("end") || !at.containsKey("destination")) yield null;
                BoundingBox from = BoundingBox.fromCorners(at.get("begin"), at.get("end"));
                BlockPos to = at.get("destination");
                yield BoundingBox.fromCorners(to, to.offset(from.getXSpan() - 1, from.getYSpan() - 1, from.getZSpan() - 1));
            }
        };
    }

    private static String askToKill(AgentTask t, String command, EntitySelector selector, CommandSourceStack source) {
        List<? extends Entity> found;
        try { found = selector.findEntities(source); } catch (CommandSyntaxException e) { return null; } // the command will report it
        long dear = found.stream().filter(e -> e instanceof Player p && p != t.player() || e instanceof TamableAnimal pet && pet.isTame() || !(e instanceof Player) && e.hasCustomName()).count();
        if (found.size() <= KILL_WITHOUT_ASKING && dear == 0) return null;
        return "VibeCraft wants to run /" + command + ". It hits " + found.size() + " entities" + (dear > 0 ? ", " + dear + " of them players, pets or named" : "") + ". Allow it? Answer yes or no.";
    }

    private static ParseResults<CommandSourceStack> parse(AgentTask t, CommandSourceStack source, String command) {
        running = true;
        try { return t.level.getServer().getCommands().getDispatcher().parse(command, source); }
        finally { running = false; }
    }

    private static CommandSourceStack source(AgentTask t, String command, CommandSource out) {
        ServerPlayer p = t.player();
        CommandSourceStack s = p != null ? p.createCommandSourceStack() : t.level.getServer().createCommandSourceStack().withLevel(t.level).withPosition(Vec3.atBottomCenterOf(t.origin));
        return s.withSource(out).withPermission(command.equals("tick") ? 3 : PERMISSION); // speeding up or freezing time is a game matter
    }

    private static JsonObject execute(AgentTask t, String command, Check check) {
        List<String> lines = new ArrayList<>();
        CommandSource out = new CommandSource() {
            @Override public void sendSystemMessage(Component m) { lines.add(m.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        };
        boolean[] ok = {false};
        int[] value = {0};
        ServerPlayer p = t.player();
        Vec3 before = p == null ? null : p.position();
        check.touches.forEach(t.history::record);
        running = true;
        summoning = check.summons ? t : null;
        try {
            t.level.getServer().getCommands().performPrefixedCommand(source(t, command.split("\\s", 2)[0], out).withCallback((success, result) -> { ok[0] |= success; value[0] = result; }), command);
        } finally {
            running = false;
            summoning = null;
        }
        if (ok[0] && !check.readOnly) t.history.commandRan();
        String note = null;
        if ((p = t.player()) != null && before != null) {
            if (p.level() != t.level) note = "The player is now in " + p.level().dimension().location() + ". Building and inspecting still happen in " + t.level.dimension().location() + " until their next request.";
            else if (p.position().distanceTo(before) > 16) {
                t.origin = p.blockPosition();
                note = "The player is now at " + t.origin.toShortString() + "; you can build around there.";
            }
        }
        String text = String.join("\n", lines);
        return Json.object("command", command, "ok", ok[0], "result", ok[0] ? value[0] : null, "output", text.length() > MAX_OUTPUT ? text.substring(0, MAX_OUTPUT) + "...(cut)" : text, "note", note);
    }

    private static JsonElement help(AgentTask t, JsonObject a) throws InterruptedException {
        String name = Json.str(a, "command", "").strip().replaceFirst("^/", "");
        return t.onServer(() -> {
            CommandSourceStack source = source(t, name.split("\\s", 2)[0], CommandSource.NULL);
            var dispatcher = t.level.getServer().getCommands().getDispatcher();
            running = true;
            try {
                if (name.isEmpty()) return Json.object("commands", Json.strings(new TreeSet<>(dispatcher.getRoot().getChildren().stream().filter(n -> n.canUse(source)).map(CommandNode::getName).toList())));
                CommandNode<CommandSourceStack> node = dispatcher.findNode(List.of(name.split("\\s+")));
                if (node == null || !node.canUse(source)) throw new ToolException("There is no command \"" + name + "\" for you. Call this without 'command' to see all.");
                List<String> usage = dispatcher.getSmartUsage(node, source).values().stream().limit(80).map(u -> name + " " + u).toList();
                return Json.object("usage", Json.strings(usage.isEmpty() ? List.of(name) : usage));
            } finally { running = false; }
        });
    }

    // Looking

    private static JsonElement status(AgentTask t) {
        ServerPlayer p = t.player();
        if (p == null) throw new ToolException("No player is attached to this request.");
        JsonArray items = new JsonArray(), effects = new JsonArray();
        JsonObject worn = new JsonObject();
        for (EquipmentSlot s : EquipmentSlot.values()) if (!p.getItemBySlot(s).isEmpty()) worn.addProperty(s.getName(), describe(p.getItemBySlot(s)));
        for (int i = 0; i < 36; i++) if (!p.getInventory().getItem(i).isEmpty()) items.add((i < 9 ? "hotbar." + i : "inventory." + (i - 9)) + ": " + describe(p.getInventory().getItem(i)));
        p.getActiveEffects().forEach(e -> effects.add(e.getEffect().getRegisteredName() + " " + (e.getAmplifier() + 1) + (e.isInfiniteDuration() ? "" : " for " + e.getDuration() / 20 + "s")));
        String looking = p.pick(100, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? Builder.name(p.level().getBlockState(hit.getBlockPos())) + " at " + hit.getBlockPos().toShortString() : null;
        var level = p.serverLevel();
        return Json.object("name", p.getGameProfile().getName(), "position", p.blockPosition(), "facing", p.getDirection().getName(), "dimension", level.dimension().location(), "biome", level.getBiome(p.blockPosition()).getRegisteredName(),
                "looking_at", looking, "game_mode", p.gameMode.getGameModeForPlayer().getName(), "health", p.getHealth(), "max_health", p.getMaxHealth(), "food", p.getFoodData().getFoodLevel(), "xp_level", p.experienceLevel,
                "effects", effects, "equipment", worn, "items", items, "day", level.getDayTime() / 24000, "time_of_day", level.getDayTime() % 24000, "weather", level.isThundering() ? "thunder" : level.isRaining() ? "rain" : "clear",
                "difficulty", level.getDifficulty().getKey());
    }

    private static String describe(ItemStack s) { return s.getCount() + " " + BuiltInRegistries.ITEM.getKey(s.getItem()) + (s.isEnchanted() ? " (enchanted)" : ""); }

    private static JsonElement entities(AgentTask t, JsonObject a) {
        int radius = Json.num(a, "radius", 64);
        ServerPlayer p = t.player();
        Vec3 from = p == null ? Vec3.atCenterOf(t.origin) : p.position();
        var level = p == null ? t.level : p.serverLevel();
        EntityType<?> only = a.has("type") ? EntityType.byString(a.get("type").getAsString()).orElseThrow(() -> new ToolException("There is no entity type " + a.get("type") + ". Use search_registry.")) : null;
        List<Entity> found = level.getEntities(p, new AABB(from, from).inflate(radius), e -> only == null || e.getType() == only).stream().sorted(Comparator.comparingDouble(e -> e.distanceToSqr(from))).toList();
        Map<String, Integer> totals = new LinkedHashMap<>();
        JsonArray nearest = new JsonArray();
        for (Entity e : found) {
            totals.merge(EntityType.getKey(e.getType()).toString(), 1, Integer::sum);
            if (nearest.size() < 40) nearest.add(Json.object("type", EntityType.getKey(e.getType()), "at", e.blockPosition(), "distance", e.distanceTo(p == null ? e : p), "health", e instanceof LivingEntity l ? l.getHealth() : null,
                    "name", e.hasCustomName() || e instanceof Player ? e.getName().getString() : null, "tame", e instanceof TamableAnimal pet && pet.isTame() ? true : null, "uuid", e.getStringUUID()));
        }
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
        return Json.object("found", hits.size(), "ids", Json.strings(hits.stream().limit(80).toList()));
    }

    private static String named(String item) {
        Item i = BuiltInRegistries.ITEM.get(ResourceLocation.parse(item));
        return i.getDescription().getString().toLowerCase(Locale.ROOT).replace(' ', '_');
    }
}
