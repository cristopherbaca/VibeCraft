package dev.vibebuilding.ui;

import dev.vibebuilding.mod.VibeBuilding;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Tells the world owner's own client to open the setup screen. Carries no data; keys never travel over the network. */
public record SetupPayload() implements CustomPacketPayload {
    public static final Type<SetupPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeBuilding.MOD_ID, "setup"));
    public static final StreamCodec<ByteBuf, SetupPayload> CODEC = StreamCodec.unit(new SetupPayload());
    @Override public Type<SetupPayload> type() { return TYPE; }
}
