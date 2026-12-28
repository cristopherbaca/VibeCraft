package dev.vibecreator.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.vibecreator.agent.AgentTask;
import dev.vibecreator.agent.PilotService;
import dev.vibecreator.ai.AiException;
import dev.vibecreator.discovery.DiscoveryTools;
import dev.vibecreator.game.GameTools;
import dev.vibecreator.mod.VibeCreator;
import dev.vibecreator.ui.BuildPayload;
import dev.vibecreator.ui.ChatPayload;
import dev.vibecreator.ui.Selections;
import dev.vibecreator.ui.SetupPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** /claude "prompt" and its subcommands. Brigadier tries literals before the prompt argument. */
public final class ClaudeCommand {
    private ClaudeCommand() {}

    private interface Action { void run(PilotService s, CommandSourceStack src) throws Exception; }

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("claude").requires(ClaudeCommand::allowed)
                .executes(c -> run(c, ClaudeCommand::chat))
                .then(Commands.literal("chat").executes(c -> run(c, ClaudeCommand::chat)))
                .then(Commands.literal("speed").then(Commands.literal("instant").executes(c -> speed(c, "instant"))).then(Commands.literal("normal").executes(c -> speed(c, "normal")))
                        .then(Commands.literal("cinematic").executes(c -> speed(c, "cinematic"))))
                .then(Commands.literal("help").executes(c -> run(c, ClaudeCommand::help)))
                .then(Commands.literal("setup").executes(c -> run(c, ClaudeCommand::setup)))
                .then(Commands.literal("status").executes(c -> run(c, ClaudeCommand::status)))
                .then(Commands.literal("palette").executes(c -> run(c, ClaudeCommand::palette)))
                .then(Commands.literal("cancel").executes(c -> run(c, (s, src) -> {
                    AgentTask t = s.current();
                    if (t != null) t.cancel();
                    say(src, t == null ? "Nothing is running." : "Stopping...");
                })))
                .then(Commands.literal("confirm").executes(c -> run(c, (s, src) -> {
                    AgentTask t = s.current();
                    if (t == null || !t.answer("yes")) say(src, "There is nothing to confirm.");
                })))
                .then(Commands.literal("undo").executes(c -> run(c, (s, src) -> {
                    say(src, s.undo(() -> say(src, "Undo finished.")));
                })))
                .then(Commands.literal("inspect").then(Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> prompt(c, true))))
                .then(Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> prompt(c, false))));
    }

    /** The single-player world owner always may; on servers it takes operator permission. */
    private static boolean allowed(CommandSourceStack src) {
        if (GameTools.isAgentCommand()) return false; // the AI must not answer its own questions
        PilotService s = VibeCreator.service();
        if (src.getEntity() instanceof ServerPlayer p && src.getServer().isSingleplayerOwner(p.getGameProfile())) return true;
        return src.hasPermission(s == null ? 3 : s.config.permissionLevel);
    }

    private static int prompt(CommandContext<CommandSourceStack> c, boolean readOnly) {
        return run(c, (s, src) -> {
            String text = PromptParser.parse(StringArgumentType.getString(c, "prompt"));
            AgentTask open = s.current();
            if (open != null && open.isWaiting() && !readOnly) { open.answer(text); return; }
            Direction facing = src.getEntity() == null ? Direction.SOUTH : src.getEntity().getDirection();
            var server = src.getServer();
            AgentTask task = s.newTask(src.getLevel(), BlockPos.containing(src.getPosition()), facing, readOnly, m -> server.execute(() -> say(src, m)));
            task.status = m -> server.execute(() -> window(src, ChatPayload.STATUS, m));
            if (src.getEntity() instanceof ServerPlayer p) {
                task.playerId = p.getUUID();
                task.view = () -> showSite(p, task);
                Selections.Area area = Selections.of(p);
                if (area != null) task.markedArea = "The player marked the area from [" + area.min().toShortString() + "] to [" + area.max().toShortString() + "] with the Blueprint Tablet. Build there: the marked blocks are the ground or corners, and the build may rise above them.";
            }
            s.start(task, text);
        });
    }

    private static int run(CommandContext<CommandSourceStack> c, Action a) {
        try {
            PilotService s = VibeCreator.service();
            if (s == null) throw new AiException("VibeCreator could not start. Check config/vibecreator/config.json and the game log.");
            a.run(s, c.getSource());
            return 1;
        } catch (PromptParser.PromptException | AiException e) {
            say(c.getSource(), e.getMessage());
        } catch (Exception e) {
            VibeCreator.LOGGER.error("Command failed", e);
            say(c.getSource(), "That did not work. Details are in the game log.");
        }
        return 0;
    }

    /** Sends to the player's Claude window. @return false when there is none, e.g. for the console */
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

    private static void chat(PilotService s, CommandSourceStack src) { if (!window(src, ChatPayload.OPEN, s.config.buildSpeed)) help(s, src); }

    private static int speed(CommandContext<CommandSourceStack> c, String speed) {
        return run(c, (s, src) -> {
            s.config.buildSpeed = speed;
            s.config.save();
            if (!window(src, ChatPayload.SPEED, speed)) say(src, "Building speed: " + speed);
        });
    }

    private static void say(CommandSourceStack src, String m) {
        if (window(src, ChatPayload.MESSAGE, m)) return;
        src.sendSystemMessage(Component.literal("[Claude] ").withStyle(ChatFormatting.GOLD).append(Component.literal(m).withStyle(ChatFormatting.WHITE)));
    }

    private static void help(PilotService s, CommandSourceStack src) {
        say(src, """
                Commands:
                /claude  - open the chat window (or press K)
                /claude "anything"  - build it, or do it in the game
                /claude inspect "question"  - look without changing anything
                /claude setup | status | palette
                /claude speed instant | normal | cinematic
                /claude cancel | undo | confirm""");
    }

    private static void setup(PilotService s, CommandSourceStack src) {
        if (src.getEntity() instanceof ServerPlayer p && src.getServer().isSingleplayerOwner(p.getGameProfile()))
            PacketDistributor.sendToPlayer(p, new SetupPayload());
        else say(src, "On a server, set provider to \"api\" in config/vibecreator/config.json, set the ANTHROPIC_API_KEY environment variable, and restart.");
    }

    private static void status(PilotService s, CommandSourceStack src) {
        AgentTask t = s.current();
        long addons = DiscoveryTools.mods().stream().filter(DiscoveryTools.InstalledMod::createAddon).count();
        say(src, "Provider: " + (s.config.provider.isEmpty() ? "not set up (/claude setup)" : s.config.provider + ", " + s.config.model)
                + "\nCreate addons found: " + addons + "\n" + (t == null ? "Idle." : "Working: " + t.stage + " (" + t.placed + " blocks)") + "\nUndo steps: " + s.undoSteps());
    }

    private static void palette(PilotService s, CommandSourceStack src) {
        StringBuilder sb = new StringBuilder("Building blocks available:");
        DiscoveryTools.mods().stream().filter(m -> m.blocks() > 0).sorted((a, b) -> b.blocks() - a.blocks()).limit(30)
                .forEach(m -> sb.append("\n").append(m.name()).append(" ").append(m.version()).append(": ").append(m.blocks()).append(m.createAddon() ? " (Create addon)" : ""));
        say(src, sb.toString());
    }
}
