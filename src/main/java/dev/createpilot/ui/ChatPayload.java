package dev.createpilot.ui;

import dev.createpilot.mod.CreatePilot;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: a line for the Claude window, the current activity (empty when idle), or a request to open it. */
public record ChatPayload(int kind, String text) implements CustomPacketPayload {
    public static final int MESSAGE = 0, STATUS = 1, OPEN = 2;
    public static final Type<ChatPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreatePilot.MOD_ID, "chat"));
    public static final StreamCodec<ByteBuf, ChatPayload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, ChatPayload::kind, ByteBufCodecs.STRING_UTF8, ChatPayload::text, ChatPayload::new);
    @Override public Type<ChatPayload> type() { return TYPE; }
}
