package dev.createpilot.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.createpilot.agent.AgentTask;
import dev.createpilot.agent.PilotService;
import dev.createpilot.ai.AiException;
import dev.createpilot.discovery.DiscoveryTools;
import dev.createpilot.mod.CreatePilot;
import dev.createpilot.ui.SetupPayload;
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
                .executes(c -> run(c, ClaudeCommand::help))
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
                    int n = s.undo(() -> say(src, "Undo finished."));
                    say(src, n < 0 ? "There is nothing to undo." : "Restoring " + n + " blocks...");
                })))
                .then(Commands.literal("inspect").then(Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> prompt(c, true))))
                .then(Commands.argument("prompt", StringArgumentType.greedyString()).executes(c -> prompt(c, false))));
    }

    /** The single-player world owner always may; on servers it takes operator permission. */
    private static boolean allowed(CommandSourceStack src) {
        PilotService s = CreatePilot.service();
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
            s.start(s.newTask(src.getLevel(), BlockPos.containing(src.getPosition()), facing, readOnly, m -> server.execute(() -> say(src, m))), text);
        });
    }

    private static int run(CommandContext<CommandSourceStack> c, Action a) {
        try {
            PilotService s = CreatePilot.service();
            if (s == null) throw new AiException("CreatePilot could not start. Check config/createpilot/config.json and the game log.");
            a.run(s, c.getSource());
            return 1;
        } catch (PromptParser.PromptException | AiException e) {
            c.getSource().sendFailure(Component.literal("[Claude] " + e.getMessage()));
        } catch (Exception e) {
            CreatePilot.LOGGER.error("Command failed", e);
            c.getSource().sendFailure(Component.literal("[Claude] That did not work. Details are in the game log."));
        }
        return 0;
    }

    private static void say(CommandSourceStack src, String m) {
        src.sendSystemMessage(Component.literal("[Claude] ").withStyle(ChatFormatting.GOLD).append(Component.literal(m).withStyle(ChatFormatting.WHITE)));
    }

    private static void help(PilotService s, CommandSourceStack src) {
        say(src, """
                Commands:
                /claude "what to build"  - build it in front of you
                /claude inspect "question"  - look without changing anything
                /claude setup | status | palette
                /claude cancel | undo | confirm""");
    }

    private static void setup(PilotService s, CommandSourceStack src) {
        if (src.getEntity() instanceof ServerPlayer p && src.getServer().isSingleplayerOwner(p.getGameProfile()))
            PacketDistributor.sendToPlayer(p, new SetupPayload());
        else say(src, "On a server, set provider to \"api\" in config/createpilot/config.json, set the ANTHROPIC_API_KEY environment variable, and restart.");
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
