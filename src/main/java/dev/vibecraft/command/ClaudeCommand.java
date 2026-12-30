package dev.vibecraft.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.AiException;
import dev.vibecraft.ai.Connection;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.discovery.DiscoveryTools;
import dev.vibecraft.game.GameTools;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.ui.BuildPayload;
import dev.vibecraft.ui.ChatPayload;
import dev.vibecraft.ui.Selections;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** /vibe "prompt" and its subcommands, also as /vibecraft and /claude. Brigadier tries literals before the prompt argument. */
public final class ClaudeCommand {
    public static final java.util.List<String> NAMES = java.util.List.of("vibe", "vibecraft", "claude");

    private ClaudeCommand() {}

    private interface Action { void run(PilotService s, CommandSourceStack src) throws Exception; }

    public static void register(RegisterCommandsEvent event) { for (String name : NAMES) event.getDispatcher().register(command(name)); }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> command(String name) {
        return Commands.literal(name).requires(ClaudeCommand::allowed)
                .executes(c -> run(c, ClaudeCommand::chat))
                .then(Commands.literal("chat").executes(c -> run(c, ClaudeCommand::chat)))
                .then(Commands.literal("speed").then(Commands.literal("instant").executes(c -> speed(c, "instant"))).then(Commands.literal("normal").executes(c -> speed(c, "normal")))
                        .then(Commands.literal("cinematic").executes(c -> speed(c, "cinematic"))))
                .then(Commands.literal("help").executes(c -> run(c, ClaudeCommand::help)))
                .then(Commands.literal("setup").executes(c -> run(c, ClaudeCommand::setup)))
                .then(Commands.literal("connections").executes(c -> run(c, ClaudeCommand::connections)))
                .then(Commands.literal("settings").executes(c -> run(c, (s, src) -> { if (!screen(src, "settings")) say(src, "Settings are in config/vibecraft/ on the server."); })))
                .then(Commands.literal("reconnect").executes(c -> run(c, (s, src) -> checkModel(src, true))))
                .then(Commands.literal("use").then(Commands.argument("connection", StringArgumentType.word())
                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(VibeCraft.connections().all().stream().map(x -> x.id), b))
                        .executes(c -> run(c, (s, src) -> {
                            var all = VibeCraft.connections();
                            all.use(StringArgumentType.getString(c, "connection"));
                            say(src, "Now using " + all.active().title() + ".");
                            checkModel(src, true);
                        }))))
                .then(Commands.literal("status").executes(c -> run(c, ClaudeCommand::status)))
                .then(Commands.literal("palette").executes(c -> run(c, ClaudeCommand::palette)))
                .then(Commands.literal("cancel").executes(c -> run(c, (s, src) -> {
                    AgentTask t = s.current();
                    if (t != null) t.cancel();
                    say(src, t == null ? "Nothing is running." : "Stopping...");
                })))
                .then(Commands.literal("on").executes(c -> run(c, (s, src) -> control(s, src, true))))
                .then(Commands.literal("off").executes(c -> run(c, (s, src) -> control(s, src, false))))
                .then(Commands.literal("history").executes(c -> run(c, ClaudeCommand::history)))
                .then(Commands.literal("behaviors").executes(c -> run(c, ClaudeCommand::behaviors))
                        .then(behavior("approve", (s, id) -> s.scripts.approve(id) || s.automations.approve(id)))
                        .then(behavior("stop", (s, id) -> s.scripts.stop(id)))
                        .then(behavior("remove", (s, id) -> s.scripts.remove(id) || s.automations.remove(id))))
                .then(Commands.literal("confirm").executes(c -> run(c, (s, src) -> {
                    if (WAITING.containsKey(who(src))) { optIn(s, src, "yes"); return; }
                    AgentTask t = s.current();
                    if (t == null || !t.answer("yes")) say(src, "There is nothing to confirm.");
                })))
                .then(Commands.literal("undo").executes(c -> run(c, (s, src) -> {
                    say(src, s.undo(() -> say(src, "Undo finished.")));
                })))
                .then(Commands.literal("inspect").then(Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> prompt(c, true, false))))
                .then(Commands.literal("private").then(Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> prompt(c, false, true))))
                .then(Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> prompt(c, false, false)));
    }

    private interface Change { boolean run(PilotService s, String id) throws Exception; }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> behavior(String name, Change change) {
        return Commands.literal(name).then(Commands.argument("id", StringArgumentType.word()).executes(c -> run(c, (s, src) -> {
            String id = StringArgumentType.getString(c, "id");
            say(src, change.run(s, id) ? "Done: " + name + " " + id + "." : "There is no behavior " + id + " for that. /vibe behaviors lists them.");
        })));
    }

    private static void behaviors(PilotService s, CommandSourceStack src) {
        StringBuilder sb = new StringBuilder("Working in this world on their own" + (s.config.aiControl ? "" : " (all stopped, AI control is off)") + ":");
        var all = s.automations.list();
        all.addAll(s.scripts.list());
        for (var e : all) { var o = e.getAsJsonObject(); sb.append("\n").append(o.get("active").getAsBoolean() ? "> " : "- ").append(o.get("id").getAsString()).append(" (").append(o.get("kind").getAsString()).append("): ").append(o.get("description").getAsString()); }
        say(src, all.isEmpty() ? "No scripts, automations or rules in this world." : sb + "\n/vibe behaviors approve | stop | remove <id>");
    }

    private static void history(PilotService s, CommandSourceStack src) {
        StringBuilder sb = new StringBuilder("Latest actions:");
        for (var e : s.engine.log.last(15, false)) sb.append("\n").append(e.time().atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0)).append(' ').append(e.source().name().toLowerCase(java.util.Locale.ROOT)).append(e.who().isEmpty() ? "" : " " + e.who())
                .append(": ").append(e.action()).append(", ").append(e.outcome()).append(", ").append(e.millis()).append(" ms");
        say(src, sb + "\nAll of them: logs/vibecraft/actions.jsonl");
    }

    private static void control(PilotService s, CommandSourceStack src, boolean on) throws java.io.IOException {
        WAITING.remove(who(src));
        s.setAiControl(on);
        say(src, on ? "AI control is on. /vibe off stops everything at once." : "AI control is off. Requests, scripts, automations and rules have stopped. /vibe on turns it back on.");
    }

    /** Requests that came before AI control was turned on, by player. */
    private record Request(String text, boolean readOnly, boolean isPrivate) {}
    private static final java.util.Map<java.util.UUID, Request> WAITING = new java.util.concurrent.ConcurrentHashMap<>();
    private static java.util.UUID who(CommandSourceStack src) { return src.getEntity() == null ? net.minecraft.Util.NIL_UUID : src.getEntity().getUUID(); }

    /** The first request asks for permission, and a yes carries it out. */
    private static void optIn(PilotService s, CommandSourceStack src, String text) throws Exception {
        Request r = WAITING.remove(who(src));
        if (r != null && text.strip().toLowerCase(java.util.Locale.ROOT).matches("(y|yes|s|si|s\u00ed|ok|sure)[.! ]*")) {
            s.setAiControl(true);
            say(src, "AI control is on. /vibe off stops everything at once.");
            start(s, src, r.text, r.readOnly, r.isPrivate);
        } else say(src, "AI control stays off. /vibe on turns it on.");
    }

    /** The single-player world owner always may; on servers it takes operator permission. */
    private static boolean allowed(CommandSourceStack src) {
        if (GameTools.isAgentCommand()) return false; // the AI must not answer its own questions
        PilotService s = VibeCraft.service();
        if (src.getEntity() instanceof ServerPlayer p && src.getServer().isSingleplayerOwner(p.getGameProfile())) return true;
        return src.hasPermission(s == null ? 3 : s.config.permissionLevel);
    }

    private static int prompt(CommandContext<CommandSourceStack> c, boolean readOnly, boolean isPrivate) {
        return run(c, (s, src) -> {
            String text = PromptParser.parse(StringArgumentType.getString(c, "prompt"));
            AgentTask open = s.current();
            if (open != null && open.isWaiting() && !readOnly) { open.answer(text); return; }
            if (!s.config.aiControl && !VibeCraft.connections().isEmpty()) {
                if (WAITING.containsKey(who(src)) && text.length() < 20) { optIn(s, src, text); return; }
                WAITING.put(who(src), new Request(text, readOnly, isPrivate));
                say(src, "AI control is off. May the AI act in this game: change blocks, creatures, players and the world, and run game commands? You can limit it in config/vibecraft/config.json, and /vibe off stops it at any time. Answer yes or no.");
                return;
            }
            start(s, src, text, readOnly, isPrivate);
        });
    }

    private static void start(PilotService s, CommandSourceStack src, String text, boolean readOnly, boolean isPrivate) throws Exception {
        Direction facing = src.getEntity() == null ? Direction.SOUTH : src.getEntity().getDirection();
        var server = src.getServer();
        AgentTask task = s.newTask(src.getLevel(), BlockPos.containing(src.getPosition()), facing, readOnly, m -> server.execute(() -> say(src, m)));
        task.isPrivate = isPrivate;
        task.status = m -> server.execute(() -> window(src, ChatPayload.STATUS, m));
        if (src.getEntity() instanceof ServerPlayer p) {
            task.playerId = p.getUUID();
            task.view = () -> showSite(p, task);
            Selections.Area area = Selections.of(p);
            if (area != null) task.markedArea = "The player marked the area from [" + area.min().toShortString() + "] to [" + area.max().toShortString() + "] with the Blueprint Tablet. Build there: the marked blocks are the ground or corners, and the build may rise above them.";
        }
        if (VibeCraft.connections().isEmpty()) screen(src, "setup");
        s.start(task, text);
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

    /** Sends to the player's chat window. @return false when there is none, e.g. for the console */
    private static boolean window(CommandSourceStack src, int kind, String text) {
        if (!(src.getEntity() instanceof ServerPlayer p) || !p.connection.hasChannel(ChatPayload.TYPE)) return false;
        PacketDistributor.sendToPlayer(p, new ChatPayload(kind, text.length() > 8000 ? text.substring(0, 8000) + "..." : text));
        return true;
    }

    private static void showSite(ServerPlayer p, AgentTask t) {
        BlockPos min = t.siteMin, max = t.siteMax, cursor = t.cursor;
        if (min == null) Selections.send(p, new BuildPayload(BuildPayload.NO_SITE, BlockPos.ZERO, BlockPos.ZERO, BlockPos.ZERO, 0, 0));
        else Selections.send(p, new BuildPayload(BuildPayload.SITE, min, max, cursor == null ? min : cursor, t.stepDone, cursor == null ? 0 : t.stepTotal));
    }

    private static void chat(PilotService s, CommandSourceStack src) {
        if (VibeCraft.connections().isEmpty() && screen(src, "setup")) return; // the setup always comes first
        if (!window(src, ChatPayload.OPEN, s.config.buildSpeed)) { help(s, src); return; }
        checkModel(src, false);
    }

    /** Opens a screen in the world owner's own game. @return false for anyone else, whose client does not hold the connections */
    private static boolean screen(CommandSourceStack src, String name) {
        return src.getEntity() instanceof ServerPlayer p && src.getServer().isSingleplayerOwner(p.getGameProfile()) && window(src, ChatPayload.SCREEN, name);
    }

    private static volatile long lastCheck;

    /** Shows the active model and whether it answers. Free: it only asks for the list of models. */
    private static void checkModel(CommandSourceStack src, boolean now) {
        var all = VibeCraft.connections();
        var active = all.active();
        if (active == null) { say(src, "No AI is connected yet. Run /vibe setup."); return; }
        showModel(src, active);
        if (!now && System.currentTimeMillis() - lastCheck < 60_000 && all.status(active.id).state() == Connections.State.READY) return;
        lastCheck = System.currentTimeMillis();
        Thread.ofPlatform().daemon().name("VibeCraft connection check").start(() -> {
            try { all.check(active); } catch (InterruptedException ignored) { }
            src.getServer().execute(() -> { showModel(src, active); if (now && !(src.getEntity() instanceof ServerPlayer)) say(src, all.status(active.id).text()); });
        });
    }

    private static void showModel(CommandSourceStack src, Connection c) {
        var status = VibeCraft.connections().status(c.id);
        window(src, ChatPayload.MODEL, status.state() + "\n" + c.title() + "\n" + status.text());
    }

    private static void connections(PilotService s, CommandSourceStack src) {
        if (screen(src, "connections")) return;
        var all = VibeCraft.connections();
        StringBuilder sb = new StringBuilder("AI connections (switch with /vibe use <id>):");
        for (Connection c : all.all()) sb.append("\n").append(all.active().id.equals(c.id) ? "> " : "- ").append(c.id).append(": ").append(c.title());
        say(src, all.all().isEmpty() ? "No AI is connected yet. Run /vibe setup." : sb.toString());
    }

    private static int speed(CommandContext<CommandSourceStack> c, String speed) {
        return run(c, (s, src) -> {
            s.config.buildSpeed = speed;
            s.config.save();
            if (!window(src, ChatPayload.SPEED, speed)) say(src, "Building speed: " + speed);
        });
    }

    private static void say(CommandSourceStack src, String m) {
        if (window(src, ChatPayload.MESSAGE, m)) return;
        src.sendSystemMessage(Component.literal("[VibeCraft] ").withStyle(ChatFormatting.AQUA).append(Component.literal(m).withStyle(ChatFormatting.WHITE)));
    }

    private static void help(PilotService s, CommandSourceStack src) {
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

    private static void setup(PilotService s, CommandSourceStack src) {
        if (!screen(src, "setup")) say(src, "On a server, describe the connection in config/vibecraft/connections.json, put its key in an environment variable such as ANTHROPIC_API_KEY or OPENAI_API_KEY, and restart. INSTALLATION.md shows an example.");
    }

    private static void status(PilotService s, CommandSourceStack src) {
        AgentTask t = s.current();
        long addons = DiscoveryTools.mods().stream().filter(DiscoveryTools.InstalledMod::createAddon).count();
        say(src, "AI control: " + (s.config.aiControl ? "on" : "off (/vibe on)") + "\nProvider: " + (VibeCraft.connections().isEmpty() ? "not set up (/vibe setup)" : VibeCraft.connections().active().title() + ", " + VibeCraft.connections().status(VibeCraft.connections().active().id).text())
                + "\nCreate addons found: " + addons + "\n" + (t == null ? "Idle." : "Working with " + t.modelName + ": " + t.stage + " (" + t.placed + " blocks)") + "\nUndo steps: " + s.undoSteps());
    }

    private static void palette(PilotService s, CommandSourceStack src) {
        StringBuilder sb = new StringBuilder("Building blocks available:");
        DiscoveryTools.mods().stream().filter(m -> m.blocks() > 0).sorted((a, b) -> b.blocks() - a.blocks()).limit(30)
                .forEach(m -> sb.append("\n").append(m.name()).append(" ").append(m.version()).append(": ").append(m.blocks()).append(m.createAddon() ? " (Create addon)" : ""));
        say(src, sb.toString());
    }
}
