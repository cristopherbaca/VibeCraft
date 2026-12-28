package dev.vibebuilding.ui;

import dev.vibebuilding.mod.VibeBuilding;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: what to draw in the world. The building site with the block being placed, or the tablet's marked area. */
public record BuildPayload(int kind, BlockPos min, BlockPos max, BlockPos cursor, int done, int total) implements CustomPacketPayload {
    public static final int SITE = 0, NO_SITE = 1, SELECTION = 2, NO_SELECTION = 3;
    public static final Type<BuildPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeBuilding.MOD_ID, "build"));
    public static final StreamCodec<ByteBuf, BuildPayload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, BuildPayload::kind, BlockPos.STREAM_CODEC, BuildPayload::min, BlockPos.STREAM_CODEC, BuildPayload::max,
            BlockPos.STREAM_CODEC, BuildPayload::cursor, ByteBufCodecs.VAR_INT, BuildPayload::done, ByteBufCodecs.VAR_INT, BuildPayload::total, BuildPayload::new);
    @Override public Type<BuildPayload> type() { return TYPE; }
}
