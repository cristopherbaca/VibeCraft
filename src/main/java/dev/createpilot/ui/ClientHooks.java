package dev.createpilot.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.KeyMapping;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** Client only. Vanilla chat cuts input at 256 characters and collapses spaces, which would damage long prompts. */
public final class ClientHooks {
    private static final int LONG = 16_200, VANILLA = 256;

    private static final KeyMapping OPEN_CHAT = new KeyMapping("key.createpilot.chat", GLFW.GLFW_KEY_K, "CreatePilot");

    private ClientHooks() {}

    public static void init(IEventBus modBus) {
        dev.createpilot.gametest.ClientDemo.init();
        modBus.addListener(VibecodedLayer::register);
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(OPEN_CHAT));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            while (OPEN_CHAT.consumeClick()) if (mc.screen == null && mc.player != null) mc.setScreen(new ClaudeChatScreen());
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> ClaudeChatScreen.reset());
        NeoForge.EVENT_BUS.addListener((ScreenEvent.KeyPressed.Pre e) -> {
            EditBox box = chatBox(e.getScreen());
            if (box == null) return;
            adjust(box);
            boolean enter = e.getKeyCode() == GLFW.GLFW_KEY_ENTER || e.getKeyCode() == GLFW.GLFW_KEY_KP_ENTER;
            String text = box.getValue().strip();
            if (!enter || !text.startsWith("/claude ")) return;
            Minecraft mc = Minecraft.getInstance();
            mc.gui.getChat().addRecentChat(text);
            mc.player.connection.sendCommand(text.substring(1));
            mc.setScreen(null);
            e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.CharacterTyped.Pre e) -> { EditBox box = chatBox(e.getScreen()); if (box != null) adjust(box); });
    }

    public static void receive(ChatPayload p) { ClaudeChatScreen.receive(p); }

    public static void openSetup() { Minecraft.getInstance().setScreen(new SetupScreen()); }

    private static void adjust(EditBox box) { box.setMaxLength(box.getValue().startsWith("/claude") ? LONG : VANILLA); }

    private static EditBox chatBox(Object screen) {
        if (screen instanceof ChatScreen c) for (var w : c.children()) if (w instanceof EditBox b) return b;
        return null;
    }
}
