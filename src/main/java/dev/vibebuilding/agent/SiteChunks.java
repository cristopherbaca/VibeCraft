package dev.vibebuilding.agent;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import net.minecraft.world.level.ChunkPos;

import java.util.Collection;
import java.util.List;

/** Keeps chunks loaded while they are worked on. Tickets are not saved, so nothing stays loaded after a restart. Server thread only. */
final class SiteChunks {
    /** One value per holder, so overlapping sites do not release each other's chunks. */
    private final TicketType<Unit> type = TicketType.create("vibebuilding", (a, b) -> 0);
    private ServerLevel level;
    private List<ChunkPos> held = List.of();

    void hold(ServerLevel level, Collection<ChunkPos> chunks) {
        release();
        this.level = level;
        held = List.copyOf(chunks);
        for (ChunkPos c : held) level.getChunkSource().addRegionTicket(type, c, 1, Unit.INSTANCE);
    }

    void release() {
        for (ChunkPos c : held) level.getChunkSource().removeRegionTicket(type, c, 1, Unit.INSTANCE);
        held = List.of();
    }
}
