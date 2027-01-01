package dev.vibecraft.command;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.AiException;
import dev.vibecraft.ai.Connection;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.discovery.DiscoveryTools;
import dev.vibecraft.game.CommandTools;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.runtime.AuditLog;
import dev.vibecraft.ui.ChatPayload;
import dev.vibecraft.ui.Selections;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.io.IOException;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static dev.vibecraft.command.PlayerWindow.checkModel;
import static dev.vibecraft.command.PlayerWindow.openScreen;
import static dev.vibecraft.command.PlayerWindow.say;
import static net.minecraft.commands.Commands.literal;

/** /vibe "prompt" and its subcommands, also as /vibecraft and /claude. Brigadier tries literals before the prompt argument. */
public final class ClaudeCommand {
    public static final List<String> NAMES = List.of("vibe", "vibecraft", "claude");
    private static final String CONTROL_ON = "AI control is on. /vibe off stops everything at once.";
    /** An answer to the question whether the AI may act is shorter than this; anything longer is a new request. */
    private static final int LONGEST_ANSWER = 20;
    /** Permission level while the settings could not be read. */
    private static final int DEFAULT_LEVEL = 3;

    /** What the player typed, and in which way it may be answered. */
    private record Request(String text, boolean readOnly, boolean isPrivate) {}

    /** Requests that came before AI control was turned on, by player. */
    private static final Map<UUID, Request> WAITING = new ConcurrentHashMap<>();

    private interface Action { void run(PilotService s, CommandSourceStack src) throws Exception; }
    private interface Change { boolean run(PilotService s, String id) throws Exception; }

    private ClaudeCommand() {}

    public static void register(RegisterCommandsEvent event) { for (String name : NAMES) event.getDispatcher().register(command(name)); }

    private static LiteralArgumentBuilder<CommandSourceStack> command(String name) {
        return literal(name).requires(ClaudeCommand::allowed)
                .executes(c -> run(c, ClaudeCommand::chat))
                .then(simple("chat", ClaudeCommand::chat))
                .then(simple("help", (s, src) -> help(src)))
                .then(simple("setup", (s, src) -> setup(src)))
                .then(simple("connections", (s, src) -> connections(src)))
                .then(simple("settings", (s, src) -> settings(src)))
                .then(simple("reconnect", (s, src) -> checkModel(src, true)))
                .then(literal("use").then(connection()))
                .then(literal("speed").then(speed("instant")).then(speed("normal")).then(speed("cinematic")))
                .then(simple("status", ClaudeCommand::status))
                .then(simple("palette", (s, src) -> palette(src)))
                .then(simple("cancel", ClaudeCommand::cancel))
                .then(simple("confirm", ClaudeCommand::confirm))
                .then(simple("undo", (s, src) -> say(src, s.undo(result -> say(src, result)))))
                .then(simple("on", (s, src) -> control(s, src, true)))
                .then(simple("off", (s, src) -> control(s, src, false)))
                .then(simple("history", ClaudeCommand::history))
                .then(simple("behaviors", ClaudeCommand::behaviors)
                        .then(behavior("approve", (s, id) -> s.scripts.approve(id) || s.automations.approve(id)))
                        .then(behavior("stop", (s, id) -> s.scripts.stop(id)))
                        .then(behavior("remove", (s, id) -> s.scripts.remove(id) || s.automations.remove(id))))
                .then(literal("inspect").then(prompt(true, false)))
                .then(literal("private").then(prompt(false, true)))
                .then(prompt(false, false));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> simple(String name, Action action) { return literal(name).executes(c -> run(c, action)); }

    private static RequiredArgumentBuilder<CommandSourceStack, String> connection() {
        return Commands.argument("connection", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(VibeCraft.connections().all().stream().map(x -> x.id), b))
                .executes(c -> run(c, (s, src) -> {
                    Connections all = VibeCraft.connections();
                    all.use(StringArgumentType.getString(c, "connection"));
                    say(src, "Now using " + all.active().title() + ".");
                    checkModel(src, true);
                }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> speed(String speed) {
        return simple(speed, (s, src) -> {
            s.config.buildSpeed = speed;
            s.config.save();
            if (!PlayerWindow.send(src, ChatPayload.SPEED, speed)) say(src, "Building speed: " + speed);
        });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> behavior(String name, Change change) {
        return literal(name).then(Commands.argument("id", StringArgumentType.word()).executes(c -> run(c, (s, src) -> {
            String id = StringArgumentType.getString(c, "id");
            say(src, change.run(s, id) ? "Done: " + name + " " + id + "." : "There is no behavior " + id + " for that. /vibe behaviors lists them.");
        })));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> prompt(boolean readOnly, boolean isPrivate) {
        return Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> run(c, (s, src) ->
                receive(s, src, new Request(PromptParser.parse(StringArgumentType.getString(c, "prompt")), readOnly, isPrivate))));
    }

    /** The single-player world owner always may; on servers it takes operator permission. */
    private static boolean allowed(CommandSourceStack src) {
        if (CommandTools.isAgentCommand()) return false; // the AI must not answer its own questions
        PilotService s = VibeCraft.service();
        if (src.getEntity() instanceof ServerPlayer p && src.getServer().isSingleplayerOwner(p.getGameProfile())) return true;
        return src.hasPermission(s == null ? DEFAULT_LEVEL : s.config.permissionLevel);
    }

    private static int run(CommandContext<CommandSourceStack> c, Action a) {
        try {
            PilotService s = VibeCraft.service();
            if (s == null) throw new AiException("VibeCraft could not start. Check config/vibecraft/config.json and the game log.");
            a.run(s, c.getSource());
            return 1;
        } catch (PromptParser.PromptException | AiException e) {
            say(c.getSource(), e.getMessage());
        } catch (Exception e) {
            VibeCraft.LOGGER.error("Command failed", e);
            say(c.getSource(), "That did not work. Details are in the game log.");
        }
        return 0;
    }

    // Requests

    private static UUID who(CommandSourceStack src) { return src.getEntity() == null ? Util.NIL_UUID : src.getEntity().getUUID(); }

    /** A new request, or the answer to a question that is open. */
    private static void receive(PilotService s, CommandSourceStack src, Request r) throws Exception {
        AgentTask open = s.current();
        if (open != null && open.isWaiting() && !r.readOnly) open.answer(r.text);
        else if (s.config.aiControl || VibeCraft.connections().isEmpty()) start(s, src, r);
        else if (WAITING.containsKey(who(src)) && r.text.length() < LONGEST_ANSWER) optIn(s, src, r.text);
        else {
            WAITING.put(who(src), r);
            say(src, "AI control is off. May the AI act in this game: change blocks, creatures, players and the world, and run game commands? "
                    + "You can limit it in config/vibecraft/config.json, and /vibe off stops it at any time. Answer yes or no.");
        }
    }

    /** The first request asks for permission, and a yes carries it out. */
    private static void optIn(PilotService s, CommandSourceStack src, String answer) throws Exception {
        Request r = WAITING.remove(who(src));
        if (r == null || !answer.strip().toLowerCase(Locale.ROOT).matches("(y|yes|s|si|s\u00ed|ok|sure)[.! ]*")) {
            say(src, "AI control stays off. /vibe on turns it on.");
            return;
        }
        s.setAiControl(true);
        say(src, CONTROL_ON);
        start(s, src, r);
    }

    private static void start(PilotService s, CommandSourceStack src, Request r) throws AiException {
        Direction facing = src.getEntity() == null ? Direction.SOUTH : src.getEntity().getDirection();
        MinecraftServer server = src.getServer();
        AgentTask task = s.newTask(src.getLevel(), BlockPos.containing(src.getPosition()), facing, r.readOnly, m -> server.execute(() -> say(src, m)));
        task.isPrivate = r.isPrivate;
        task.status = m -> server.execute(() -> PlayerWindow.send(src, ChatPayload.STATUS, m));
        if (src.getEntity() instanceof ServerPlayer p) {
            task.playerId = p.getUUID();
            task.view = () -> PlayerWindow.showSite(p, task);
            Selections.Area area = Selections.of(p);
            if (area != null) task.markedArea = "The player marked the area from [" + area.min().toShortString() + "] to [" + area.max().toShortString()
                    + "] with the Blueprint Tablet. Build there: the marked blocks are the ground or corners, and the build may rise above them.";
        }
        if (VibeCraft.connections().isEmpty()) openScreen(src, "setup");
        s.start(task, r.text);
    }

    private static void cancel(PilotService s, CommandSourceStack src) {
        AgentTask t = s.current();
        if (t != null) t.cancel();
        say(src, t == null ? "Nothing is running." : "Stopping...");
    }

    private static void confirm(PilotService s, CommandSourceStack src) throws Exception {
        AgentTask t = s.current();
        if (WAITING.containsKey(who(src))) optIn(s, src, "yes");
        else if (t == null || !t.answer("yes")) say(src, "There is nothing to confirm.");
    }

    private static void control(PilotService s, CommandSourceStack src, boolean on) throws IOException {
        WAITING.remove(who(src));
        s.setAiControl(on);
        say(src, on ? CONTROL_ON : "AI control is off. Requests, scripts, automations and rules have stopped. /vibe on turns it back on.");
    }

    // Screens

    private static void chat(PilotService s, CommandSourceStack src) {
        if (VibeCraft.connections().isEmpty() && openScreen(src, "setup")) return; // the setup always comes first
        if (PlayerWindow.send(src, ChatPayload.OPEN, s.config.buildSpeed)) checkModel(src, false);
        else help(src);
    }

    private static void setup(CommandSourceStack src) {
        if (!openScreen(src, "setup")) say(src, "On a server, describe the connection in config/vibecraft/connections.json, put its key in an environment variable "
                + "such as ANTHROPIC_API_KEY or OPENAI_API_KEY, and restart. INSTALLATION.md shows an example.");
    }

    private static void settings(CommandSourceStack src) { if (!openScreen(src, "settings")) say(src, "Settings are in config/vibecraft/ on the server."); }

    private static void connections(CommandSourceStack src) {
        if (openScreen(src, "connections")) return;
        Connections all = VibeCraft.connections();
        Connection active = all.active();
        if (active == null) {
            say(src, "No AI is connected yet. Run /vibe setup.");
            return;
        }
        StringBuilder sb = new StringBuilder("AI connections (switch with /vibe use <id>):");
        for (Connection c : all.all()) sb.append("\n").append(active.id.equals(c.id) ? "> " : "- ").append(c.id).append(": ").append(c.title());
        say(src, sb.toString());
    }

    // Information

    private static void help(CommandSourceStack src) {
        say(src, """
                Commands:
                /vibe  - open the chat window (or press K)
                /vibe "anything"  - build it, or do it in the game
                /vibe inspect "question"  - look without changing anything
                /vibe private "anything"  - only with a model on this computer
                /vibe setup | connections | settings | status | palette
                /vibe use <connection>  - switch the AI
                /vibe speed instant | normal | cinematic
                /vibe cancel | undo | confirm
                /vibe on | off  - whether the AI may act; off stops everything at once
                /vibe behaviors | history  - scripts and automations, and what was done
                /vibecraft and /claude work the same.""");
    }

    private static void status(PilotService s, CommandSourceStack src) {
        Connections all = VibeCraft.connections();
        Connection active = all.isEmpty() ? null : all.active();
        AgentTask t = s.current();
        say(src, "AI control: " + (s.config.aiControl ? "on" : "off (/vibe on)")
                + "\nProvider: " + (active == null ? "not set up (/vibe setup)" : active.title() + ", " + all.status(active.id).text())
                + "\nCreate addons found: " + DiscoveryTools.mods().stream().filter(DiscoveryTools.InstalledMod::createAddon).count()
                + "\n" + (t == null ? "Idle." : "Working with " + t.modelName + ": " + t.stage + " (" + t.placed + " blocks)")
                + "\nUndo steps: " + s.undoSteps());
    }

    private static void palette(CommandSourceStack src) {
        StringBuilder sb = new StringBuilder("Building blocks available:");
        DiscoveryTools.mods().stream().filter(m -> m.blocks() > 0).sorted((a, b) -> b.blocks() - a.blocks()).limit(30)
                .forEach(m -> sb.append("\n").append(m.name()).append(" ").append(m.version()).append(": ").append(m.blocks()).append(m.createAddon() ? " (Create addon)" : ""));
        say(src, sb.toString());
    }

    private static void behaviors(PilotService s, CommandSourceStack src) {
        JsonArray all = s.automations.list();
        all.addAll(s.scripts.list());
        if (all.isEmpty()) {
            say(src, "No scripts, automations or rules in this world.");
            return;
        }
        StringBuilder sb = new StringBuilder("Working in this world on their own" + (s.config.aiControl ? "" : " (all stopped, AI control is off)") + ":");
        for (JsonElement e : all) {
            JsonObject o = e.getAsJsonObject();
            sb.append("\n").append(o.get("active").getAsBoolean() ? "> " : "- ").append(o.get("id").getAsString())
                    .append(" (").append(o.get("kind").getAsString()).append("): ").append(o.get("description").getAsString());
        }
        say(src, sb + "\n/vibe behaviors approve | stop | remove <id>");
    }

    private static void history(PilotService s, CommandSourceStack src) {
        StringBuilder sb = new StringBuilder("Latest actions:");
        for (AuditLog.Entry e : s.engine.log.last(15, false))
            sb.append("\n").append(e.time().atZone(ZoneId.systemDefault()).toLocalTime().withNano(0))
                    .append(' ').append(e.source().name().toLowerCase(Locale.ROOT)).append(e.who().isEmpty() ? "" : " " + e.who())
                    .append(": ").append(e.action()).append(", ").append(e.outcome()).append(", ").append(e.millis()).append(" ms");
        say(src, sb + "\nAll of them: logs/vibecraft/actions.jsonl");
    }
}
