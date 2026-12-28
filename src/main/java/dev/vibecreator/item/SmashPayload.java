package dev.vibecreator.item;

import dev.vibecreator.mod.VibeCreator;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Client to server, once per tick at high speed: where the player is about to fly, and the blocks in the way. */
public record SmashPayload(Vec3 motion, List<BlockPos> blocks) implements CustomPacketPayload {
    public static final Type<SmashPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeCreator.MOD_ID, "smash"));
    private static final StreamCodec<ByteBuf, Vec3> VEC = StreamCodec.composite(ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);
    public static final StreamCodec<ByteBuf, SmashPayload> CODEC = StreamCodec.composite(VEC, SmashPayload::motion, BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(2048)), SmashPayload::blocks, SmashPayload::new);
    @Override public Type<SmashPayload> type() { return TYPE; }
}
