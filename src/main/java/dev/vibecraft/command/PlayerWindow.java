package dev.vibecraft.command;

import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.ai.Connection;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.ui.BuildPayload;
import dev.vibecraft.ui.ChatPayload;
import dev.vibecraft.ui.Selections;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** What the server shows to whoever typed a command: in the chat window of a player with the mod, as plain text to anyone else. */
final class PlayerWindow {
    private static final int MAX_TEXT = 8000;
    /** A connection that worked is not checked again for this long when the window opens. */
    private static final long CHECK_AGAIN_MS = 60_000;

    private static volatile long lastCheck;

    private PlayerWindow() {}

    static void say(CommandSourceStack src, String m) {
        if (send(src, ChatPayload.MESSAGE, m)) return;
        src.sendSystemMessage(Component.literal("[VibeCraft] ").withStyle(ChatFormatting.AQUA).append(Component.literal(m).withStyle(ChatFormatting.WHITE)));
    }

    /** @param kind one of {@link ChatPayload}. @return false when there is no window, e.g. for the console */
    static boolean send(CommandSourceStack src, int kind, String text) {
        if (!(src.getEntity() instanceof ServerPlayer p) || !p.connection.hasChannel(ChatPayload.TYPE)) return false;
        PacketDistributor.sendToPlayer(p, new ChatPayload(kind, text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) + "..." : text));
        return true;
    }

    /** Opens a screen in the world owner's own game. @return false for anyone else, whose client does not hold the connections */
    static boolean openScreen(CommandSourceStack src, String name) {
        return src.getEntity() instanceof ServerPlayer p && src.getServer().isSingleplayerOwner(p.getGameProfile()) && send(src, ChatPayload.SCREEN, name);
    }

    static void showSite(ServerPlayer p, AgentTask t) {
        BlockPos min = t.siteMin, max = t.siteMax, cursor = t.cursor;
        if (min == null) Selections.send(p, new BuildPayload(BuildPayload.NO_SITE, BlockPos.ZERO, BlockPos.ZERO, BlockPos.ZERO, 0, 0));
        else Selections.send(p, new BuildPayload(BuildPayload.SITE, min, max, cursor == null ? min : cursor, t.stepDone, cursor == null ? 0 : t.stepTotal));
    }

    /** Shows the active model and whether it answers. Free: it only asks for the list of models. @param now even if it was just checked */
    static void checkModel(CommandSourceStack src, boolean now) {
        Connections all = VibeCraft.connections();
        Connection active = all.active();
        if (active == null) {
            say(src, "No AI is connected yet. Run /vibe setup.");
            return;
        }
        showModel(src, active);
        if (!now && System.currentTimeMillis() - lastCheck < CHECK_AGAIN_MS && all.status(active.id).state() == Connections.State.READY) return;
        lastCheck = System.currentTimeMillis();
        Thread.ofPlatform().daemon().name("VibeCraft connection check").start(() -> {
            try { all.check(active); } catch (InterruptedException e) { return; } // nobody interrupts this thread but the end of the game
            src.getServer().execute(() -> {
                showModel(src, active);
                if (now && !(src.getEntity() instanceof ServerPlayer)) say(src, all.status(active.id).text());
            });
        });
    }

    private static void showModel(CommandSourceStack src, Connection c) {
        Connections.Status status = VibeCraft.connections().status(c.id);
        send(src, ChatPayload.MODEL, status.state() + "\n" + c.title() + "\n" + status.text());
    }
}
