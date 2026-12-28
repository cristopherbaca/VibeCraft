package dev.vibecraft.ui;

import dev.vibecraft.mod.VibeCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: a line for the chat window, the current activity (empty when idle), a request to open it, the building
 * speed, the active model as "state, name, detail" on three lines, or the name of a screen for the world owner to open. */
public record ChatPayload(int kind, String text) implements CustomPacketPayload {
    public static final int MESSAGE = 0, STATUS = 1, OPEN = 2, SPEED = 3, MODEL = 4, SCREEN = 5;
    public static final Type<ChatPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "chat"));
    public static final StreamCodec<ByteBuf, ChatPayload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, ChatPayload::kind, ByteBufCodecs.STRING_UTF8, ChatPayload::text, ChatPayload::new);
    @Override public Type<ChatPayload> type() { return TYPE; }
}
