package dev.vibecraft.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.KeyMapping;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.minecraft.resources.ResourceLocation;
import dev.vibecraft.mod.VibeCraft;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** Client only. Vanilla chat cuts input at 256 characters and collapses spaces, which would damage long prompts. */
public final class ClientHooks {
    private static final int LONG = 16_200, VANILLA = 256;

    /** The old name on purpose: options.txt stores the player's own key under it. */
    private static final KeyMapping OPEN_CHAT = new KeyMapping("key.vibecreator.chat", GLFW.GLFW_KEY_K, "VibeCraft");

    private ClientHooks() {}

    public static void init(IEventBus modBus) {
        dev.vibecraft.gametest.ClientDemo.init();
        net.neoforged.fml.ModList.get().getModContainerById(VibeCraft.MOD_ID).ifPresent(m -> m.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                (container, parent) -> VibeCraft.connections().isEmpty() ? new SetupScreen(parent, null) : new ConnectionsScreen(parent)));
        modBus.addListener(VibeArmorLayer::register);
        ClientGear.init(modBus);
        SupermanFlight.init();
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(OPEN_CHAT));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderTooltipEvent.Color e) -> {
            if (!net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(e.getItemStack().getItem()).getNamespace().equals("vibecraft")) return;
            e.setBackground(Style.BASE & 0xF4FFFFFF);
            e.setBorderStart(Style.LINE_STRONG);
            e.setBorderEnd(Style.LINE);
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            while (OPEN_CHAT.consumeClick()) if (mc.screen == null && mc.player != null) mc.player.connection.sendCommand("vibe");
        });
        modBus.addListener((RegisterGuiLayersEvent e) -> e.registerAboveAll(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "progress"), BuildOverlay::hud));
        NeoForge.EVENT_BUS.addListener(BuildOverlay::render);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            var p = mc.player;
            if (p == null || mc.isPaused() || mc.options.getCameraType().isFirstPerson() || !p.getAbilities().flying || p.tickCount % 2 != 0 || !dev.vibecraft.item.VibeGear.wearsFullSet(p)) return;
            for (int i = 0; i < 2; i++) p.level().addParticle(dev.vibecraft.item.VibeMode.trail(p), p.getRandomX(0.8), p.getY() + 0.7 + p.getRandom().nextDouble() * 0.4, p.getRandomZ(0.8), 0, -0.02, 0);
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> { ClaudeChatScreen.reset(); BuildOverlay.reset(); SupermanFlight.reset(); });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.KeyPressed.Pre e) -> {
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
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.CharacterTyped.Pre e) -> { EditBox box = chatBox(e.getScreen()); if (box != null) adjust(box); });
    }

    public static void receive(BuildPayload p) { BuildOverlay.receive(p); }

    public static void receive(dev.vibecraft.runtime.ClientBridge.Request p) { ClientActions.run(p); }

    public static void receive(ChatPayload p) { ClaudeChatScreen.receive(p); }

    /** Only sent to the owner of a single-player world. */
    static void openScreen(String name) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.hasSingleplayerServer()) return;
        mc.setScreen(name.equals("setup") || VibeCraft.connections().isEmpty() ? new SetupScreen() : name.equals("settings") ? new SettingsScreen(null) : new ConnectionsScreen(null));
    }

    public static void openNavigator(net.minecraft.world.InteractionHand hand) { Minecraft.getInstance().setScreen(new NavigatorScreen()); }

    private static boolean ours(String text) { return text.matches("(?s)/(vibe|vibecraft|claude)( .*)?"); }

    private static void adjust(EditBox box) { box.setMaxLength(ours(box.getValue()) ? LONG : VANILLA); }

    private static EditBox chatBox(Object screen) {
        if (screen instanceof ChatScreen c) for (var w : c.children()) if (w instanceof EditBox b) return b;
        return null;
    }
}
