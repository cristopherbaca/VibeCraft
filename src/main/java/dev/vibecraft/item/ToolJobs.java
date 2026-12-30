package dev.vibecraft.item;

import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.AiException;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.world.Builder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/** Large changes by hand-held tools go through the same builder as the AI's: paced over ticks, visible while they grow, and undone with /vibe undo. */
public final class ToolJobs {
    interface Work { void run(AgentTask task) throws Exception; }

    private ToolJobs() {}

    static boolean allowed(ServerPlayer p) {
        if (p.server.isSingleplayerOwner(p.getGameProfile()) || p.hasPermissions(GearPolicy.get().buildPermission)) return true;
        say(p, Component.translatable("message.vibecraft.not_allowed"));
        return false;
    }

    static void say(ServerPlayer p, Component c) { p.displayClientMessage(c, true); }

    /** Server thread. Protected blocks stay. */
    static void run(ServerPlayer p, Map<BlockPos, BlockState> wanted) {
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        wanted.forEach((pos, state) -> { if (p.level().isLoaded(pos) && !GearPolicy.get().isProtected(p.level().getBlockState(pos))) plan.put(pos, state); });
        if (plan.isEmpty()) { say(p, Component.translatable("message.vibecraft.nothing")); return; }
        run(p, t -> Builder.place(t, plan), Component.translatable("message.vibecraft.placed", plan.size()));
    }

    static void run(ServerPlayer p, Work work, Component done) {
        PilotService s = VibeCraft.service();
        if (s == null || !allowed(p)) return;
        AgentTask task = s.newTask(p.serverLevel(), p.blockPosition(), p.getDirection(), false, m -> p.server.execute(() -> p.sendSystemMessage(Component.literal(m))));
        task.playerId = p.getUUID();
        task.planned = true;
        task.source = dev.vibecraft.runtime.Source.PLAYER;
        try {
            s.startTool(task, () -> {
                try {
                    work.run(task);
                    p.server.execute(() -> say(p, done));
                } catch (ToolException e) { p.server.execute(() -> say(p, Component.literal(String.valueOf(e.getMessage())))); }
            });
        } catch (AiException e) { say(p, Component.literal(e.getMessage())); }
    }
}
