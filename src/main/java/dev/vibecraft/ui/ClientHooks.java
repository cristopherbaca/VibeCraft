package dev.vibecraft.ui;

import dev.vibecraft.gametest.ClientDemo;
import dev.vibecraft.item.VibeGear;
import dev.vibecraft.item.VibeMode;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.runtime.ClientBridge;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** Client only: keys, layers, tooltips, and the chat, which vanilla cuts at 256 characters and strips of double spaces. That would damage long prompts. */
public final class ClientHooks {
    private static final int LONG = 16_200, VANILLA = 256;

    /** The old name on purpose: options.txt stores the player's own key under it. */
    private static final KeyMapping OPEN_CHAT = new KeyMapping("key.vibecreator.chat", GLFW.GLFW_KEY_K, "VibeCraft");

    private ClientHooks() {}

    public static void init(IEventBus modBus) {
        ClientDemo.init();
        ModList.get().getModContainerById(VibeCraft.MOD_ID).ifPresent(m -> m.registerExtensionPoint(IConfigScreenFactory.class,
                (container, parent) -> VibeCraft.connections().isEmpty() ? new SetupScreen(parent, null) : new ConnectionsScreen(parent)));
        modBus.addListener(VibeArmorLayer::register);
        ClientGear.init(modBus);
        SupermanFlight.init();
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(OPEN_CHAT));
        modBus.addListener((RegisterGuiLayersEvent e) -> e.registerAboveAll(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "progress"), BuildOverlay::hud));
        NeoForge.EVENT_BUS.addListener(ClientHooks::colorTooltip);
        NeoForge.EVENT_BUS.addListener(ClientHooks::tick);
        NeoForge.EVENT_BUS.addListener(BuildOverlay::render);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            ClaudeChatScreen.reset();
            BuildOverlay.reset();
            SupermanFlight.reset();
        });
        NeoForge.EVENT_BUS.addListener(ClientHooks::sendLongCommand);
        NeoForge.EVENT_BUS.addListener((ScreenEvent.CharacterTyped.Pre e) -> {
            EditBox box = chatBox(e.getScreen());
            if (box != null) adjust(box);
        });
    }

    private static void colorTooltip(RenderTooltipEvent.Color e) {
        if (!BuiltInRegistries.ITEM.getKey(e.getItemStack().getItem()).getNamespace().equals(VibeCraft.MOD_ID)) return;
        e.setBackground(Style.BASE & 0xF4FFFFFF);
        e.setBorderStart(Style.LINE_STRONG);
        e.setBorderEnd(Style.LINE);
    }

    private static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        while (OPEN_CHAT.consumeClick()) if (mc.screen == null && mc.player != null) mc.player.connection.sendCommand("vibe");
        if (mc.player != null && !mc.isPaused() && !mc.options.getCameraType().isFirstPerson()) drawTrail(mc.player);
    }

    /** The player's own flight trail. Everybody else gets it from the server, see VibeMode. */
    private static void drawTrail(Player p) {
        if (!p.getAbilities().flying || p.tickCount % 2 != 0 || !VibeGear.wearsFullSet(p)) return;
        for (int i = 0; i < 2; i++) p.level().addParticle(VibeMode.trail(p), p.getRandomX(0.8), p.getY() + 0.7 + p.getRandom().nextDouble() * 0.4, p.getRandomZ(0.8), 0, -0.02, 0);
    }

    /** Sends our own commands from the chat as they were typed. */
    private static void sendLongCommand(ScreenEvent.KeyPressed.Pre e) {
        EditBox box = chatBox(e.getScreen());
        if (box == null) return;
        adjust(box);
        boolean enter = e.getKeyCode() == GLFW.GLFW_KEY_ENTER || e.getKeyCode() == GLFW.GLFW_KEY_KP_ENTER;
        String text = box.getValue().strip();
        if (!enter || !ours(text) || !text.contains(" ")) return;
        Minecraft mc = Minecraft.getInstance();
        mc.gui.getChat().addRecentChat(text);
        mc.player.connection.sendCommand(text.substring(1));
        mc.setScreen(null);
        e.setCanceled(true);
    }

    public static void receive(BuildPayload p) { BuildOverlay.receive(p); }

    public static void receive(ClientBridge.Request p) { ClientActions.run(p); }

    public static void receive(ChatPayload p) { ClaudeChatScreen.receive(p); }

    /** Only sent to the owner of a single-player world. */
    static void openScreen(String name) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.hasSingleplayerServer()) return;
        if (name.equals("setup") || VibeCraft.connections().isEmpty()) mc.setScreen(new SetupScreen());
        else mc.setScreen(name.equals("settings") ? new SettingsScreen(null) : new ConnectionsScreen(null));
    }

    public static void openNavigator() { Minecraft.getInstance().setScreen(new NavigatorScreen()); }

    private static boolean ours(String text) { return text.matches("(?s)/(vibe|vibecraft|claude)( .*)?"); }

    private static void adjust(EditBox box) { box.setMaxLength(ours(box.getValue()) ? LONG : VANILLA); }

    private static EditBox chatBox(Screen screen) {
        if (screen instanceof ChatScreen c) for (var w : c.children()) if (w instanceof EditBox b) return b;
        return null;
    }
}
