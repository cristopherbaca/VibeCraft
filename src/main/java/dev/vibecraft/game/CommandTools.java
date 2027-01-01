package dev.vibecraft.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.command.ClaudeCommand;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The game's own commands for the AI: what it may run, what it has to ask first, and what undo can take back. */
public final class CommandTools {
    /** What a command block may do. Bans, operators, saving and stopping the server need more. */
    private static final int PERMISSION = 2;
    /** Speeding up or freezing time is a game matter, though the game itself asks for more. */
    private static final int TICK_PERMISSION = 3;
    private static final Set<String> ADMIN = Set.of("op", "deop", "ban", "ban-ip", "pardon", "pardon-ip", "banlist", "kick", "whitelist", "stop", "save-all", "save-on", "save-off", "publish",
            "setidletimeout", "transfer", "debug", "jfr", "perf");
    private static final Set<String> BLOCKS = Set.of("setblock", "fill", "clone"), CHANGES_CONTENTS = Set.of("data", "item", "loot"), READS = Set.of("locate", "list", "seed");
    private static final int MAX_COMMANDS = 50, MAX_BOX = 262_144, KILL_WITHOUT_ASKING = 50, MAX_OUTPUT = 4000, MAX_USAGE = 80;
    /** A command that moves the player further than this many blocks moves the place where the AI may build, too. */
    private static final int TELEPORT = 16;

    /** Server thread only: set while the AI's own command runs. */
    private static boolean running;
    private static AgentTask summoning;

    private CommandTools() {}

    /** Keeps the AI from operating its own controls, such as answering its own questions. */
    public static boolean isAgentCommand() { return running; }

    /** So that undo can remove what a command summoned. */
    public static void onJoin(EntityJoinLevelEvent e) {
        if (summoning != null && e.getLevel() == summoning.level && !e.loadedFromDisk() && !(e.getEntity() instanceof Player)) summoning.history.spawned(e.getEntity());
    }

    static void register(ActionRegistry actions) {
        actions.in("game", Permission.COMMANDS).add("run_commands", "Runs Minecraft commands in order, as the player and from the player's position (@s, ~ ~ ~ and ^ ^ ^ work), even in survival worlds without cheats. Returns each command's output. "
                        + "This is how you do everything that is not building: give, tp, summon, effect, enchant, gamemode, time, weather, gamerule, difficulty, xp, attribute, item, data, locate, place, "
                        + "function, scoreboard, bossbar, title, particle, playsound, and the commands of installed mods. Server administration is not available. Check unfamiliar syntax with get_command_help.",
                Schema.object().req("commands", Schema.array(Schema.string(), MAX_COMMANDS), "The leading / is optional"), CommandTools::run, Trait.GUARDS_ITSELF, Trait.DESTRUCTIVE);
        actions.in("game", Permission.READ).add("get_command_help", "Exact syntax of a command in this game, including commands from mods. Without 'command': the names of all commands.",
                Schema.object().opt("command", Schema.string(), "e.g. \"effect\" or \"effect give\""), CommandTools::help);
    }

    /** What has to happen before a command may run. @param lost blocks it would overwrite that are not the AI's own. @param question for the player, or null */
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

    private static String firstWord(String command) { return command.split("\\s", 2)[0]; }

    private static String root(CommandContextBuilder<?> c) { return c.getNodes().isEmpty() ? "" : c.getNodes().getFirst().getNode().getName(); }

    private static Check check(AgentTask t, String command) {
        String name = firstWord(command).toLowerCase(Locale.ROOT);
        if (name.isEmpty()) throw new ToolException("The command is empty.");
        if (ADMIN.contains(name)) throw new ToolException("Server administration is not available to you.");
        if (ClaudeCommand.NAMES.contains(name)) throw new ToolException("/" + name + " is for the player, not for you.");
        boolean reads = READS.contains(name) || command.matches("(data get|time query|gamerule \\S+$).*");
        if (t.readOnly && !reads) throw new ToolException("This is an inspection. Nothing may be changed.");

        CommandSourceStack source = source(t, name, CommandSource.NULL);
        CommandContextBuilder<CommandSourceStack> top = parse(t, source, command).getContext();
        boolean summons = root(top).equals("summon"), nestedKill = false;
        for (var c = top.getChild(); c != null; c = c.getChild()) { // what "execute ... run" leads to
            String nested = root(c);
            if (BLOCKS.contains(nested)) throw new ToolException("Run " + nested + " directly, not inside another command, so that it can be undone. Or use the building tools.");
            summons |= nested.equals("summon");
            nestedKill |= nested.equals("kill");
        }

        String question = nestedKill ? "VibeCraft wants to run /" + command + ". Allow it? Answer yes or no." : null;
        if (name.equals("kill") && top.getArguments().get("targets") instanceof ParsedArgument<?, ?> p && p.getResult() instanceof EntitySelector selector)
            question = askToKill(t, command, selector, source);

        List<BlockPos> touches = new ArrayList<>();
        int lost = 0;
        if (BLOCKS.contains(name)) lost = overwritten(t, command, name, positions(top, source), source, touches);
        else if (CHANGES_CONTENTS.contains(name) && !reads && source.getLevel() == t.level)
            positions(top, source).values().stream().filter(q -> t.level.isInWorldBounds(q) && t.level.isLoaded(q)).forEach(touches::add);
        return new Check(touches, lost, question, reads, summons);
    }

    /** The positions in a command, by the names of its arguments. */
    private static Map<String, BlockPos> positions(CommandContextBuilder<CommandSourceStack> c, CommandSourceStack source) {
        Map<String, BlockPos> at = new LinkedHashMap<>();
        c.getArguments().forEach((name, arg) -> { if (arg.getResult() instanceof Coordinates p) at.put(name, p.getBlockPos(source)); });
        return at;
    }

    /** Checks a block command like the building tools. @param touches receives every block it changes. @return how many of them exist and are not the AI's own */
    private static int overwritten(AgentTask t, String command, String name, Map<String, BlockPos> at, CommandSourceStack source, List<BlockPos> touches) {
        if (at.isEmpty()) return 0;
        if (source.getLevel() != t.level) throw new ToolException("The player is in another dimension now. Blocks there can be changed with their next request.");
        BoundingBox box = target(name, at);
        if (box == null) return 0;
        if (Json.volume(box) > MAX_BOX) throw new ToolException("That box is too large for a command. Use fill_region or copy_structure.");
        t.checkBuild(new BlockPos(box.minX(), box.minY(), box.minZ()));
        t.checkBuild(new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
        t.checkRead(box);
        int lost = 0;
        for (BlockPos q : blocks(box)) {
            touches.add(q.immutable());
            if (!t.level.getBlockState(q).isAir() && !t.history.contains(q)) lost++;
        }
        if (name.equals("clone") && command.endsWith(" move"))
            for (BlockPos q : blocks(BoundingBox.fromCorners(at.get("begin"), at.get("end")))) touches.add(q.immutable());
        return lost;
    }

    private static Iterable<BlockPos> blocks(BoundingBox b) { return BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()); }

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
        try { found = selector.findEntities(source); }
        catch (CommandSyntaxException e) { return null; } // the command will report it
        long dear = found.stream().filter(e -> isDear(t, e)).count();
        if (found.size() <= KILL_WITHOUT_ASKING && dear == 0) return null;
        return "VibeCraft wants to run /" + command + ". It hits " + found.size() + " entities" + (dear > 0 ? ", " + dear + " of them players, pets or named" : "") + ". Allow it? Answer yes or no.";
    }

    private static boolean isDear(AgentTask t, Entity e) {
        if (e instanceof Player p) return p != t.player();
        return e instanceof TamableAnimal pet && pet.isTame() || e.hasCustomName();
    }

    private static ParseResults<CommandSourceStack> parse(AgentTask t, CommandSourceStack source, String command) {
        running = true;
        try { return dispatcher(t).parse(command, source); }
        finally { running = false; }
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher(AgentTask t) { return t.level.getServer().getCommands().getDispatcher(); }

    private static CommandSourceStack source(AgentTask t, String command, CommandSource out) {
        ServerPlayer p = t.player();
        CommandSourceStack s = p != null ? p.createCommandSourceStack() : t.level.getServer().createCommandSourceStack().withLevel(t.level).withPosition(Vec3.atBottomCenterOf(t.origin));
        return s.withSource(out).withPermission(command.equals("tick") ? TICK_PERMISSION : PERMISSION);
    }

    /** Collects what a command says, successes and failures alike. */
    private record Output(List<String> lines) implements CommandSource {
        @Override public void sendSystemMessage(Component m) { lines.add(m.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }

    private static JsonObject execute(AgentTask t, String command, Check check) {
        Output out = new Output(new ArrayList<>());
        boolean[] ok = {false};
        int[] value = {0};
        ServerPlayer p = t.player();
        Vec3 before = p == null ? null : p.position();
        check.touches.forEach(t.history::record);
        running = true;
        summoning = check.summons ? t : null;
        try {
            CommandSourceStack source = source(t, firstWord(command), out).withCallback((success, result) -> {
                ok[0] |= success;
                value[0] = result;
            });
            t.level.getServer().getCommands().performPrefixedCommand(source, command);
        } finally {
            running = false;
            summoning = null;
        }
        if (ok[0] && !check.readOnly) t.history.commandRan();
        String text = String.join("\n", out.lines);
        return Json.object("command", command, "ok", ok[0], "result", ok[0] ? value[0] : null,
                "output", text.length() > MAX_OUTPUT ? text.substring(0, MAX_OUTPUT) + "...(cut)" : text, "note", follow(t, before));
    }

    /** After a teleport the AI may work around the new place. @param before where the player was, or null. @return what the AI should know about it, or null */
    private static String follow(AgentTask t, Vec3 before) {
        ServerPlayer p = t.player();
        if (p == null || before == null) return null;
        if (p.level() != t.level) return "The player is now in " + p.level().dimension().location() + ". Building and inspecting still happen in " + t.level.dimension().location() + " until their next request.";
        if (p.position().distanceTo(before) <= TELEPORT) return null;
        t.origin = p.blockPosition();
        return "The player is now at " + t.origin.toShortString() + "; you can build around there.";
    }

    private static JsonElement help(AgentTask t, JsonObject a) throws InterruptedException {
        String name = Json.str(a, "command", "").strip().replaceFirst("^/", "");
        return t.onServer(() -> {
            CommandSourceStack source = source(t, firstWord(name), CommandSource.NULL);
            CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(t);
            running = true;
            try {
                if (name.isEmpty()) return Json.object("commands", Json.strings(new TreeSet<>(dispatcher.getRoot().getChildren().stream().filter(n -> n.canUse(source)).map(CommandNode::getName).toList())));
                CommandNode<CommandSourceStack> node = dispatcher.findNode(List.of(name.split("\\s+")));
                if (node == null || !node.canUse(source)) throw new ToolException("There is no command \"" + name + "\" for you. Call this without 'command' to see all.");
                List<String> usage = dispatcher.getSmartUsage(node, source).values().stream().limit(MAX_USAGE).map(u -> name + " " + u).toList();
                return Json.object("usage", Json.strings(usage.isEmpty() ? List.of(name) : usage));
            } finally { running = false; }
        });
    }
}
