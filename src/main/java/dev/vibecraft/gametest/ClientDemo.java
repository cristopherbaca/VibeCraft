package dev.vibecraft.gametest;

import dev.vibecraft.item.VibeGear;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.ui.ClaudeChatScreen;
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
    private static final String PROMPT = System.getProperty("vibecraft.demo");
    private static int ticks = -1, busySince = -1, live;

    private ClientDemo() {}

    public static void init() { if (PROMPT != null) NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick(Minecraft.getInstance())); }

    private static void tick(Minecraft mc) {
        if (mc.player == null) {
            if (ticks == -1 && mc.screen instanceof TitleScreen) {
                ticks = 0;
                mc.options.pauseOnLostFocus = false;
                mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
                if (PROMPT.startsWith("open:")) { mc.createWorldOpenFlows().openWorld(PROMPT.substring(5), mc::stop); return; }
                mc.createWorldOpenFlows().createFreshLevel("demo-" + System.currentTimeMillis(), new LevelSettings("Demo", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(42, true, false), r -> r.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
            return;
        }
        ticks++;
        var server = mc.getSingleplayerServer();
        if (PROMPT.startsWith("open:")) { // a world of an older version: what became of its items?
            if (ticks == 40) server.execute(() -> {
                var p = server.getPlayerList().getPlayers().getFirst();
                java.util.List<String> found = new java.util.ArrayList<>();
                for (var slot : EquipmentSlot.values()) if (!p.getItemBySlot(slot).isEmpty()) found.add(BuiltInRegistries.ITEM.getKey(p.getItemBySlot(slot).getItem()).toString());
                found.add("block " + BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(new net.minecraft.core.BlockPos(2, -58, 2)).getBlock()));
                if (p.level().getBlockEntity(new net.minecraft.core.BlockPos(3, -58, 2)) instanceof net.minecraft.world.Container c) for (int i = 0; i < 6; i++) if (!c.getItem(i).isEmpty()) found.add(c.getItem(i).getCount() + " " + BuiltInRegistries.ITEM.getKey(c.getItem(i).getItem()));
                VibeCraft.LOGGER.info("[demo] old world: {}, Vibe Mode {}", found, dev.vibecraft.item.VibeMode.isActive(p));
            });
            if (ticks == 60) shot(mc, "old-world");
            if (ticks == 70) mc.stop();
            return;
        }
        if (ticks == 40) server.execute(() -> {
            var p = server.getPlayerList().getPlayers().getFirst();
            p.setItemSlot(EquipmentSlot.HEAD, VibeGear.HELMET.toStack());
            p.setItemSlot(EquipmentSlot.CHEST, VibeGear.CHESTPLATE.toStack());
            p.setItemSlot(EquipmentSlot.LEGS, VibeGear.LEGGINGS.toStack());
            p.setItemSlot(EquipmentSlot.FEET, VibeGear.BOOTS.toStack());
            p.setItemSlot(EquipmentSlot.MAINHAND, VibeGear.SWORD.toStack());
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
            CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "vibecraft"));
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
        if (PROMPT.equals("gear") && ticks > 125) { gear(mc, server); return; }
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
        float p = dev.vibecraft.ui.BuildOverlay.progress();
        if (p > 0.3f && p < 0.9f && ++live % 25 == 5) {
            shot(mc, "live-" + live / 25);
            mc.setScreen(live / 25 % 2 == 0 ? null : new ClaudeChatScreen());
        }
        if (ticks < 200 || VibeCraft.service() == null) return;
        if (VibeCraft.service().current() != null) busySince = ticks;
        if (ticks == busySince + 20) {
            shot(mc, "chat-done");
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayers().getFirst();
                VibeCraft.LOGGER.info("[demo] time {}, carrying {}, nearby {}", sp.level().getDayTime() % 24000, sp.getInventory().items.stream().filter(i -> !i.isEmpty()).toList(),
                        sp.level().getEntities(sp, sp.getBoundingBox().inflate(48)).stream().map(e -> e.getName().getString()).toList());
            });
        }
        if (ticks == busySince + 25) { mc.setScreen(null); mc.options.hideGui = true; }
        if (ticks == busySince + 60) shot(mc, "result");
        if (ticks == busySince + 70) mc.stop();
    }

    private static final java.util.List<String> HELD = java.util.List.of("vibe_axe", "vibe_bow", "vibe_crossbow", "vibe_shield", "vibe_staff", "vibe_gauntlet"), SCREENS = java.util.List.of("setup", "connections", "settings", "gear", "navigator", "chat", "picker", "models", "backpack", "forge");

    /** Every kind of item in hand, the helmet's display, all screens, and the armor with Vibe Mode off. */
    private static void gear(Minecraft mc, net.minecraft.server.MinecraftServer server) {
        java.util.function.Consumer<java.util.function.Consumer<net.minecraft.server.level.ServerPlayer>> run = c -> server.execute(() -> c.accept(server.getPlayerList().getPlayers().getFirst()));
        java.util.function.Function<String, net.minecraft.world.item.ItemStack> make = n -> BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, n)).getDefaultInstance();
        int t = ticks - 130, n = t / 14;
        if (t == -2) {
            mc.player.closeContainer(); // not setScreen(null): the creative screen's own menu would swallow all slot updates
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            run.accept(p -> {
                dev.vibecraft.item.Abilities.set(p, p.getItemBySlot(EquipmentSlot.HEAD), "scan", "creatures_ores");
                var l = p.serverLevel();
                l.setBlockAndUpdate(p.blockPosition().offset(3, 0, 6), net.minecraft.world.level.block.Blocks.DIAMOND_ORE.defaultBlockState());
                l.setBlockAndUpdate(p.blockPosition().offset(-2, 0, 4), dev.vibecraft.item.VibeForge.BLOCK.get().defaultBlockState());
                l.setBlockAndUpdate(p.blockPosition().offset(-4, 0, 5), dev.vibecraft.item.VibeItems.BLOCK.get().defaultBlockState());
                var stand = new net.minecraft.world.entity.decoration.ArmorStand(p.serverLevel(), p.getX() + 0.9, p.getY(), p.getZ() + 3);
                stand.setYRot(180);
                stand.setItemSlot(EquipmentSlot.HEAD, dev.vibecraft.item.VibeGear.HELMET.toStack());
                stand.setItemSlot(EquipmentSlot.CHEST, dev.vibecraft.item.VibeGear.CHESTPLATE.toStack());
                stand.setItemSlot(EquipmentSlot.LEGS, dev.vibecraft.item.VibeGear.LEGGINGS.toStack());
                stand.setItemSlot(EquipmentSlot.FEET, dev.vibecraft.item.VibeGear.BOOTS.toStack());
                p.serverLevel().addFreshEntity(stand);
                net.minecraft.world.entity.EntityType.COW.spawn(l, p.blockPosition().offset(1, 0, 7), net.minecraft.world.entity.MobSpawnType.COMMAND);
                p.teleportTo(l, p.getX(), p.getY(), p.getZ(), 0, 12);
                p.getInventory().add(make.apply("vibe_backpack"));
                for (String i : new String[]{"vibe_ingot", "vibe_alloy", "vibe_crystal", "vibe_energy_cell", "vibe_essence"}) p.getInventory().add(make.apply(i).copyWithCount(5));
            });
        }
        if (t < 0) return;
        if (n < HELD.size()) {
            if (t % 14 == 0) run.accept(p -> p.setItemSlot(EquipmentSlot.MAINHAND, make.apply(HELD.get(n))));
            if (t % 14 == 3 && (n == 1 || n == 3)) mc.options.keyUse.setDown(true);
            if (t % 14 == 8) run.accept(p -> VibeCraft.LOGGER.info("[demo] server scan {} {}", dev.vibecraft.item.VibeMode.scan(p), p.getItemBySlot(EquipmentSlot.HEAD).getComponentsPatch()));
            if (t == 5 || t == 19) net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.vibecraft.item.Abilities.Change(39, "scan", t == 5 ? "creatures" : "creatures_ores"));
            if (t % 14 == 9) VibeCraft.LOGGER.info("[demo] client {} {} scan {}, ores seen {}, cows marked {}", mc.player.getItemBySlot(EquipmentSlot.HEAD).getComponentsPatch(), mc.player.inventoryMenu.getSlot(5).getItem().getComponentsPatch(), dev.vibecraft.item.VibeMode.scan(mc.player), dev.vibecraft.ui.ClientGear.seen(), java.util.stream.StreamSupport.stream(mc.level.entitiesForRendering().spliterator(), false).filter(mc::shouldEntityAppearGlowing).count());
            if (t % 14 == 10) shot(mc, "held-" + HELD.get(n));
            if (t % 14 == 11) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            if (t % 14 == 12) shot(mc, "third-" + HELD.get(n));
            if (t % 14 == 13) { mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.keyUse.setDown(false); }
            return;
        }
        int m = n - HELD.size();
        if (m < SCREENS.size()) {
            String name = SCREENS.get(m);
            if (t % 14 == 0) switch (name) {
                case "backpack" -> run.accept(p -> dev.vibecraft.item.Backpack.open(p, p.getInventory().items.stream().filter(i -> i.is(dev.vibecraft.item.Backpack.BACKPACK)).findFirst().orElseThrow()));
                case "forge" -> run.accept(p -> { var b = p.blockPosition().offset(-2, 0, 4); dev.vibecraft.item.VibeForge.BLOCK.get().defaultBlockState().useWithoutItem(p.level(), p, new net.minecraft.world.phys.BlockHitResult(b.getCenter(), net.minecraft.core.Direction.UP, b, false)); });
                case "navigator" -> { run.accept(p -> { p.closeContainer(); p.setItemSlot(EquipmentSlot.MAINHAND, make.apply("vibe_compass")); dev.vibecraft.item.Navigator.act(p, new dev.vibecraft.item.Navigator.Action("add", 0, "Home")); }); mc.setScreen(null); }
                default -> mc.setScreen(dev.vibecraft.ui.ClientGear.screen(name));
            }
            if (t % 14 == 4 && name.equals("navigator")) mc.setScreen(dev.vibecraft.ui.ClientGear.screen(name));
            if (t % 14 == 12) shot(mc, "screen-" + name);
            return;
        }
        t -= (HELD.size() + SCREENS.size()) * 14;
        if (t == 0) { mc.player.closeContainer(); mc.options.fov().set(42); mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT); run.accept(p -> dev.vibecraft.item.Abilities.change(p, new dev.vibecraft.item.Abilities.Change(38, "vibe_mode", "off"))); }
        if (t == 20) shot(mc, "armor-calm");
        if (t == 22) mc.stop();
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
                for (int z : new int[]{70, 130}) server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "fill -10 -50 " + z + " 10 -30 " + (z + 8) + (z == 70 ? " minecraft:bedrock" : " minecraft:stone_bricks"));
            });
        }
        if (ticks == 142) { p.getAbilities().flying = true; p.onUpdateAbilities(); }
        if (ticks == 150) { shot(mc, "chat-welcome"); }
        if (ticks == 152) { mc.setScreen(null); mc.options.setCameraType(CameraType.THIRD_PERSON_BACK); }
        if (ticks == 160) { p.setYRot(0); p.setXRot(0); start = p.position(); VibeCraft.LOGGER.info("[demo] hovering {} at {}", p.getAbilities().flying, start); }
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
        if (ticks >= 160 && ticks <= 264 && (ticks % 4 == 0 || ticks > 220 && ticks < 236)) VibeCraft.LOGGER.info("[demo] tick {} speed {} moved {} pos {} flying {} server {}", ticks, dev.vibecraft.ui.SupermanFlight.speed(), String.format("%.2f", p.position().distanceTo(new net.minecraft.world.phys.Vec3(p.xo, p.yo, p.zo))), p.position(), p.getAbilities().flying, server.getPlayerList().getPlayers().getFirst().position());
        if (ticks == 264) {
            VibeCraft.LOGGER.info("[demo] stopped after {} blocks", String.format("%.1f", p.position().distanceTo(start)));
            server.execute(() -> {
                var level = server.overworld();
                for (int z : new int[]{74, 134, 215}) VibeCraft.LOGGER.info("[demo] hole at z {}: {} air", z, net.minecraft.core.BlockPos.betweenClosedStream(-10, -60, z, 10, z == 215 ? -44 : -30, z).filter(q -> level.getBlockState(q).isAir()).count());
            });
        }
        if (ticks == 275) mc.stop();
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "demo-" + name + ".png", mc.getMainRenderTarget(), m -> VibeCraft.LOGGER.info("[demo] {}", m.getString()));
    }
}
