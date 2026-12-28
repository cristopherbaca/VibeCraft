package dev.vibecreator.gametest;

import dev.vibecreator.item.VibeCreatorGear;
import dev.vibecreator.mod.VibeCreator;
import dev.vibecreator.ui.ClaudeChatScreen;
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
    private static final String PROMPT = System.getProperty("vibecreator.demo");
    private static int ticks = -1, busySince = -1, live;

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
            p.setItemSlot(EquipmentSlot.HEAD, VibeCreatorGear.HELMET.toStack());
            p.setItemSlot(EquipmentSlot.CHEST, VibeCreatorGear.CHESTPLATE.toStack());
            p.setItemSlot(EquipmentSlot.LEGS, VibeCreatorGear.LEGGINGS.toStack());
            p.setItemSlot(EquipmentSlot.FEET, VibeCreatorGear.BOOTS.toStack());
            p.setItemSlot(EquipmentSlot.MAINHAND, VibeCreatorGear.SWORD.toStack());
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
            CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(ResourceLocation.fromNamespaceAndPath(VibeCreator.MOD_ID, "vibecreator"));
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
        if (PROMPT.isBlank() && ticks > 140) {
            superman(mc, server);
            return;
        }
        if (ticks == 130) {
            var chat = new ClaudeChatScreen();
            mc.setScreen(chat);
        }
        if (ticks == 138) shot(mc, "chat-welcome");
        if (ticks == 146 && mc.screen instanceof ClaudeChatScreen c) c.demo(PROMPT);
        if (ticks == 152) shot(mc, "chat-start");
        float p = dev.vibecreator.ui.BuildOverlay.progress();
        if (p > 0.3f && p < 0.9f && ++live % 25 == 5) {
            shot(mc, "live-" + live / 25);
            mc.setScreen(live / 25 % 2 == 0 ? null : new ClaudeChatScreen());
        }
        if (ticks < 200 || VibeCreator.service() == null) return;
        if (VibeCreator.service().current() != null) busySince = ticks;
        if (ticks == busySince + 20) {
            shot(mc, "chat-done");
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayers().getFirst();
                VibeCreator.LOGGER.info("[demo] time {}, carrying {}, nearby {}", sp.level().getDayTime() % 24000, sp.getInventory().items.stream().filter(i -> !i.isEmpty()).toList(),
                        sp.level().getEntities(sp, sp.getBoundingBox().inflate(48)).stream().map(e -> e.getName().getString()).toList());
            });
        }
        if (ticks == busySince + 25) { mc.setScreen(null); mc.options.hideGui = true; }
        if (ticks == busySince + 60) shot(mc, "result");
        if (ticks == busySince + 70) mc.stop();
    }

    private static net.minecraft.world.phys.Vec3 start;

    /** Survival mode, two stone walls, then a dive into the ground. */
    private static void superman(Minecraft mc, net.minecraft.server.MinecraftServer server) {
        var p = mc.player;
        if (ticks == 141) {
            mc.setScreen(new ClaudeChatScreen());
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayers().getFirst();
                sp.setGameMode(GameType.SURVIVAL);
                sp.setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
                sp.teleportTo(sp.serverLevel(), 0.5, -40, 0.5, 0, 0);
                for (int z : new int[]{70, 130}) server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "fill -10 -50 " + z + " 10 -30 " + (z + 8) + " minecraft:stone_bricks");
            });
        }
        if (ticks == 142) { p.getAbilities().flying = true; p.onUpdateAbilities(); }
        if (ticks == 150) { shot(mc, "chat-welcome"); }
        if (ticks == 152) { mc.setScreen(null); mc.options.setCameraType(CameraType.THIRD_PERSON_BACK); }
        if (ticks == 160) { p.setYRot(0); p.setXRot(0); start = p.position(); VibeCreator.LOGGER.info("[demo] hovering {} at {}", p.getAbilities().flying, start); }
        if (ticks >= 160 && ticks < 250) { mc.options.keyUp.setDown(true); mc.options.keySprint.setDown(true); }
        if (ticks == 172) shot(mc, "fly-start");
        if (ticks == 175) { // look from the side
            var eye = new net.minecraft.world.entity.decoration.ArmorStand(mc.level, p.getX() + 5, p.getY() - 0.6, p.getZ() + 3.5);
            eye.setYRot(90);
            eye.yHeadRot = eye.yHeadRotO = eye.yRotO = 90;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.setCameraEntity(eye);
        }
        if (ticks == 176) { shot(mc, "fly-side"); mc.setCameraEntity(p); }
        if (ticks == 180) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        if (ticks == 184) shot(mc, "fly-front");
        if (ticks == 186) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        if (ticks == 200) shot(mc, "fly-fast");
        if (ticks == 208) server.execute(() -> { // only now are these chunks loaded
            for (int z : new int[]{196, 226}) server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "fill -10 -60 " + z + " 10 -44 " + (z + 29) + " minecraft:stone");
        });
        if (ticks == 220) p.setXRot(35);
        if (ticks == 226) p.setXRot(-30);
        if (ticks == 256) { p.setYRot(180); p.setXRot(25); }
        if (ticks == 260) shot(mc, "dive");
        if (ticks == 250) { mc.options.keyUp.setDown(false); mc.options.keySprint.setDown(false); start = p.position(); }
        if (ticks >= 160 && ticks <= 264 && (ticks % 4 == 0 || ticks > 220 && ticks < 236)) VibeCreator.LOGGER.info("[demo] tick {} speed {} moved {} pos {} flying {} server {}", ticks, dev.vibecreator.ui.SupermanFlight.speed(), String.format("%.2f", p.position().distanceTo(new net.minecraft.world.phys.Vec3(p.xo, p.yo, p.zo))), p.position(), p.getAbilities().flying, server.getPlayerList().getPlayers().getFirst().position());
        if (ticks == 264) {
            VibeCreator.LOGGER.info("[demo] stopped after {} blocks", String.format("%.1f", p.position().distanceTo(start)));
            server.execute(() -> {
                var level = server.overworld();
                for (int z : new int[]{74, 134, 215}) VibeCreator.LOGGER.info("[demo] hole at z {}: {} air", z, net.minecraft.core.BlockPos.betweenClosedStream(-10, -60, z, 10, z == 215 ? -44 : -30, z).filter(q -> level.getBlockState(q).isAir()).count());
            });
        }
        if (ticks == 275) mc.stop();
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "demo-" + name + ".png", mc.getMainRenderTarget(), m -> VibeCreator.LOGGER.info("[demo] {}", m.getString()));
    }
}
