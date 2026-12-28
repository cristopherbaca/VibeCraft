package dev.createpilot.gametest;

import dev.createpilot.item.VibecodedGear;
import dev.createpilot.mod.CreatePilot;
import dev.createpilot.ui.ClaudeChatScreen;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Development only: plays through the client features and takes screenshots. ./gradlew runClient -Pdemo="what to build" */
public final class ClientDemo {
    private static final String PROMPT = System.getProperty("createpilot.demo");
    private static int ticks = -1, busySince = -1;

    private ClientDemo() {}

    public static void init() { if (PROMPT != null) NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick(Minecraft.getInstance())); }

    private static void tick(Minecraft mc) {
        if (mc.player == null) {
            if (ticks == -1 && mc.screen instanceof TitleScreen) {
                ticks = 0;
                mc.options.pauseOnLostFocus = false;
                mc.createWorldOpenFlows().createFreshLevel("demo-" + System.currentTimeMillis(), new LevelSettings("Demo", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(42, true, false), r -> r.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
            return;
        }
        ticks++;
        var server = mc.getSingleplayerServer();
        if (ticks == 40) server.execute(() -> {
            var p = server.getPlayerList().getPlayers().getFirst();
            p.setItemSlot(EquipmentSlot.HEAD, VibecodedGear.HELMET.toStack());
            p.setItemSlot(EquipmentSlot.CHEST, VibecodedGear.CHESTPLATE.toStack());
            p.setItemSlot(EquipmentSlot.LEGS, VibecodedGear.LEGGINGS.toStack());
            p.setItemSlot(EquipmentSlot.FEET, VibecodedGear.BOOTS.toStack());
            p.setItemSlot(EquipmentSlot.MAINHAND, VibecodedGear.SWORD.toStack());
        });
        if (ticks == 60) mc.options.fov().set(42);
        if (ticks == 60) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        if (ticks == 90) shot(mc, "armor");
        if (ticks == 92) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        if (ticks == 97) shot(mc, "armor-back");
        if (ticks == 100) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            var screen = new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), true);
            mc.setScreen(screen);
            CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(ResourceLocation.fromNamespaceAndPath(CreatePilot.MOD_ID, "vibecoded"));
            try {
                var pages = CreativeModeInventoryScreen.class.getDeclaredField("pages");
                pages.setAccessible(true);
                for (Object page : (java.util.List<?>) pages.get(screen))
                    if (((net.neoforged.neoforge.client.gui.CreativeTabsScreenPage) page).getVisibleTabs().contains(tab)) screen.setCurrentPage((net.neoforged.neoforge.client.gui.CreativeTabsScreenPage) page);
                var select = CreativeModeInventoryScreen.class.getDeclaredMethod("selectTab", CreativeModeTab.class);
                select.setAccessible(true);
                select.invoke(screen, tab);
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
        if (ticks == 120) shot(mc, "creative-tab");
        if (ticks == 125) mc.options.fov().set(70);
        if (ticks == 130 && PROMPT.isBlank()) { mc.stop(); return; }
        if (ticks == 130) {
            var chat = new ClaudeChatScreen();
            mc.setScreen(chat);
            chat.demo(PROMPT);
        }
        if (ticks == 300) shot(mc, "chat-working");
        if (ticks < 200 || CreatePilot.service() == null) return;
        if (CreatePilot.service().current() != null) busySince = ticks;
        if (ticks == busySince + 20) shot(mc, "chat-done");
        if (ticks == busySince + 25) { mc.setScreen(null); mc.options.hideGui = true; }
        if (ticks == busySince + 60) shot(mc, "result");
        if (ticks == busySince + 70) mc.stop();
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "demo-" + name + ".png", mc.getMainRenderTarget(), m -> CreatePilot.LOGGER.info("[demo] {}", m.getString()));
    }
}
