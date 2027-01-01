package dev.vibecraft.gametest;

import dev.vibecraft.item.VibeGear;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.ui.ClaudeChatScreen;
import dev.vibecraft.ui.ClientGear;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.List;

/** Development only: plays through the client features and takes screenshots. ./gradlew runClient -Pdemo="what to build" */
public final class ClientDemo {
    private static final String PROMPT = System.getProperty("vibecraft.demo");
    private static int ticks = -1, busySince = -1, live;

    private ClientDemo() {}

    public static void init() {
        if (PROMPT == null) return;
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick(Minecraft.getInstance()));
        // The way another mod adds an action.
        if (PROMPT.equals("runtime")) NeoForge.EVENT_BUS.addListener((dev.vibecraft.action.RegisterActionsEvent e) -> e.registry().in("demo", dev.vibecraft.action.Permission.READ)
                .add("demo_double", "Doubles a number", dev.vibecraft.tool.Schema.object().req("n", dev.vibecraft.tool.Schema.integer(0, 100), ""), (t, a) -> dev.vibecraft.tool.Json.object("result", a.get("n").getAsInt() * 2)));
    }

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
                List<String> found = new java.util.ArrayList<>();
                for (var slot : EquipmentSlot.values()) if (!p.getItemBySlot(slot).isEmpty()) found.add(BuiltInRegistries.ITEM.getKey(p.getItemBySlot(slot).getItem()).toString());
                found.add("block " + BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(new net.minecraft.core.BlockPos(2, -58, 2)).getBlock()));
                if (p.level().getBlockEntity(new net.minecraft.core.BlockPos(3, -58, 2)) instanceof net.minecraft.world.Container c) for (int i = 0; i < 6; i++) if (!c.getItem(i).isEmpty()) found.add(c.getItem(i).getCount() + " " + BuiltInRegistries.ITEM.getKey(c.getItem(i).getItem()));
                VibeCraft.LOGGER.info("[demo] old world: {}, Vibe Mode {}", found, dev.vibecraft.item.VibeMode.isActive(p));
            });
            if (ticks == 60) shot(mc, "old-world");
            if (ticks == 60) VibeCraft.LOGGER.info("[demo] behaviors after the restart: {} {}", VibeCraft.service().scripts.list(), VibeCraft.service().automations.list());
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
        if (PROMPT.equals("runtime")) { if (ticks == 60) Thread.ofPlatform().daemon().start(() -> runtime(mc, server)); return; }
        if (PROMPT.equals("armor")) { inspect(mc, server); return; }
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
                for (Object page : (List<?>) pages.get(screen))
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

    /** Presses the button once around: reading, building, and off as before. */
    private static boolean settingsExplainAccess(Minecraft mc) {
        var screen = ClientGear.screen("settings");
        mc.setScreen(screen);
        boolean all = true;
        for (int i = 0; i < 3; i++) {
            String before = VibeCraft.connections().externalMcp();
            String label = Component.translatable("gui.vibecraft.settings.mcp." + before).getString();
            for (var w : List.copyOf(screen.children())) if (w instanceof AbstractButton b && b.getMessage().getString().equals(label)) { b.onPress(); break; }
            all &= !VibeCraft.connections().externalMcp().equals(before) && !ClientGear.message(screen).isEmpty();
        }
        mc.setScreen(null);
        return all;
    }

    /** What needs a real player and a real client: the opt-in, player actions, client actions, and behavior that outlives the world. */
    private static void runtime(Minecraft mc, net.minecraft.server.MinecraftServer server) {
        var service = VibeCraft.service();
        var sp = server.getPlayerList().getPlayers().getFirst();
        boolean before = service.config.aiControl, confirm = service.config.confirmScripts;
        java.util.function.BiConsumer<String, Boolean> check = (what, ok) -> VibeCraft.LOGGER.info("[demo] {} {}", ok ? "PASS" : "FAIL", what);
        java.util.function.BiFunction<String, Object[], com.google.gson.JsonObject> call = (name, args) -> {
            var r = service.engine.execute(service.backgroundTask(sp.serverLevel(), sp.blockPosition(), sp.getUUID(), dev.vibecraft.runtime.Source.AGENT, "demo"), name, dev.vibecraft.tool.Json.object(args));
            String text = r.json().toString();
            VibeCraft.LOGGER.info("[demo] {} -> {}", name, text.substring(0, Math.min(300, text.length())));
            return r.json().isJsonObject() ? r.json().getAsJsonObject() : new com.google.gson.JsonObject();
        };
        java.util.function.Consumer<String> command = c -> { server.submit(() -> server.getCommands().performPrefixedCommand(sp.createCommandSourceStack().withPermission(4), c)).join(); };
        try {
            command.accept("vibe off");
            check.accept("off blocks everything", call.apply("get_player_context", new Object[0]).toString().contains("ai_control_off"));
            command.accept("vibe \"hello\"");
            command.accept("vibe \"no\"");
            check.accept("a no keeps it off", !service.config.aiControl && service.current() == null);
            command.accept("vibe on");
            check.accept("on", service.config.aiControl);
            check.accept("an action of another mod", call.apply("demo_double", new Object[]{"n", 21}).get("result").getAsInt() == 42);
            var state = call.apply("modify_player", new Object[]{"attributes", com.google.gson.JsonParser.parseString("[{id:'minecraft:player.block_interaction_range',value:9}]"), "effects", com.google.gson.JsonParser.parseString("[{id:'speed',level:2,seconds:60}]"), "food", 7, "walk_speed", 0.15});
            check.accept("modify_player", sp.blockInteractionRange() >= 9 && sp.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED) && sp.getFoodData().getFoodLevel() == 7 && state.has("attributes"));
            call.apply("give_items", new Object[]{"items", com.google.gson.JsonParser.parseString("[{id:'minecraft:diamond',count:70}]")});
            check.accept("give_items", sp.getInventory().countItem(net.minecraft.world.item.Items.DIAMOND) == 70);
            call.apply("set_player_slot", new Object[]{"equipment", "offhand", "id", "minecraft:torch", "count", 3});
            check.accept("set_player_slot", sp.getOffhandItem().is(net.minecraft.world.item.Items.TORCH));
            check.accept("teleport refuses walls", call.apply("teleport_player", new Object[]{"to", sp.blockPosition().below(1)}).has("error"));
            var to = sp.blockPosition().offset(10, 0, 0);
            call.apply("teleport_player", new Object[]{"to", to});
            check.accept("teleport_player", sp.blockPosition().equals(to));
            var pig = java.util.UUID.fromString(call.apply("spawn_entities", new Object[]{"type", "minecraft:pig", "at", to.offset(12, 0, 0), "behavior", "follow"}).getAsJsonArray("spawned").get(0).getAsString());
            Thread.sleep(6000);
            check.accept("a creature follows", server.submit(() -> sp.serverLevel().getEntity(pig).distanceTo(sp) < 6).join());
            check.accept("send_message", call.apply("send_message", new Object[]{"text", "Hello", "style", "title"}).get("sent_to").getAsInt() == 1);
            check.accept("get_client_view", call.apply("get_client_view", new Object[0]).get("camera").getAsString().equals("first_person"));
            call.apply("set_client_view", new Object[]{"camera", "behind", "hud", false});
            check.accept("set_client_view", mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK && mc.options.hideGui);
            check.accept("take_screenshot", java.nio.file.Files.size(mc.gameDirectory.toPath().resolve(call.apply("take_screenshot", new Object[]{"name", "demo"}).get("file").getAsString())) > 1000);
            check.accept("settings explain the access of outside programs", mc.submit(() -> settingsExplainAccess(mc)).join());
            service.config.confirmScripts = false;
            call.apply("write_script", new Object[]{"id", "demo_timer", "description", "Counts", "permissions", new com.google.gson.JsonArray(), "source", "vibe.every(20, () => vibe.store.set('n', vibe.store.get('n', 0) + 1))"});
            check.accept("script runs", call.apply("run_script", new Object[]{"id", "demo_timer"}).get("keeps_running").getAsBoolean());
            call.apply("set_mechanic", new Object[]{"id", "demo_rule", "description", "No fall damage", "mechanic", "fall_damage", "factor", 0});
            for (String c : new String[]{"vibe behaviors", "vibe history", "vibe status"}) command.accept(c);
            Thread.sleep(1000);
            mc.execute(() -> { mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen("")); });
            Thread.sleep(1000);
            mc.execute(() -> shot(mc, "commands"));
            Thread.sleep(500);
        } catch (Exception e) { VibeCraft.LOGGER.error("[demo] FAIL", e); }
        finally {
            service.config.confirmScripts = confirm;
            if (!before) VibeCraft.LOGGER.info("[demo] AI control was off before; it stays on in this run folder");
            mc.execute(mc::stop);
        }
    }

    /** Player, and each piece alone on an armor stand, from all sides, by day and at night. */
    private static void inspect(Minecraft mc, net.minecraft.server.MinecraftServer server) {
        int t = ticks - 60;
        if (t == 0) {
            mc.options.fov().set(38);
            mc.options.hideGui = true;
            server.execute(() -> {
                var p = server.getPlayerList().getPlayers().getFirst();
                var level = p.serverLevel();
                var pieces = java.util.List.of(VibeGear.HELMET, VibeGear.CHESTPLATE, VibeGear.LEGGINGS, VibeGear.BOOTS);
                for (int i = 0; i < 5; i++) {
                    var stand = new net.minecraft.world.entity.decoration.ArmorStand(level, 20.5 + 1.5 * i, p.getY(), 20.5);
                    for (int k = 0; k < 4; k++) if (i == k || i == 4) stand.setItemSlot(EquipmentSlot.values()[5 - k], pieces.get(k).toStack());
                    stand.setYRot(160);
                    level.addFreshEntity(stand);
                }
            });
        }
        if (t < 0) return;
        int view = t / 14;
        String[] names = {"front", "front-left", "side", "back-left", "back", "night", "to-the-stands", "stands", "calm"};
        if (view >= names.length) { mc.stop(); return; }
        if (t % 14 == 0) {
            if (view < 6) mc.options.setCameraType(view < 2 || view == 5 ? CameraType.THIRD_PERSON_FRONT : CameraType.THIRD_PERSON_BACK);
            server.execute(() -> {
                var p = server.getPlayerList().getPlayers().getFirst();
                p.serverLevel().setDayTime(view == 4 ? 16000 : 5000);
                if (view == 6) p.teleportTo(p.serverLevel(), 23.5, p.getY(), 14.5, 0, 8);
            });
            if (view == 6) mc.options.setCameraType(CameraType.FIRST_PERSON);
            if (view == 8) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        }
        // The camera follows the head, so the body is turned against it.
        float[] turn = {0, 40, 90, 40, 0, 40, 0, 0, -35};
        mc.player.setXRot(view == 6 || view == 7 ? 8 : 14);
        mc.player.setYBodyRot(mc.player.getYRot() + turn[view]);
        mc.player.yBodyRotO = mc.player.yBodyRot;
        if (t % 14 == 12) shot(mc, "inspect-" + names[view]);
    }

    private static final List<String> HELD = java.util.List.of("vibe_axe", "vibe_bow", "vibe_crossbow", "vibe_shield", "vibe_staff", "vibe_gauntlet"), SCREENS = java.util.List.of("setup", "connections", "settings", "gear", "navigator", "chat", "picker", "models", "backpack", "forge");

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
            if (t % 14 == 9) VibeCraft.LOGGER.info("[demo] client {} {} scan {}, ores seen {}, cows marked {}", mc.player.getItemBySlot(EquipmentSlot.HEAD).getComponentsPatch(), mc.player.inventoryMenu.getSlot(5).getItem().getComponentsPatch(), dev.vibecraft.item.VibeMode.scan(mc.player), ClientGear.seen(), java.util.stream.StreamSupport.stream(mc.level.entitiesForRendering().spliterator(), false).filter(mc::shouldEntityAppearGlowing).count());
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
                default -> mc.setScreen(ClientGear.screen(name));
            }
            if (t % 14 == 4 && name.equals("navigator")) mc.setScreen(ClientGear.screen(name));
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
