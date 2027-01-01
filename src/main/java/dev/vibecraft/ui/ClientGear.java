package dev.vibecraft.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.vibecraft.ai.Capabilities;
import dev.vibecraft.ai.ModelInfo;
import dev.vibecraft.item.Abilities;
import dev.vibecraft.item.Backpack;
import dev.vibecraft.item.Navigator;
import dev.vibecraft.item.VibeForge;
import dev.vibecraft.item.VibeGear;
import dev.vibecraft.item.VibeMode;
import dev.vibecraft.item.VibeRanged;
import dev.vibecraft.item.VibeShield;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.item.CompassItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** Client side of the equipment: keys, screens, the helmet's display and scan, item model states and the energy bolt. */
public final class ClientGear {
    static final KeyMapping MODE = key("mode", GLFW.GLFW_KEY_R), VIBE = key("vibe_mode", GLFW.GLFW_KEY_V), GEAR = key("gear", GLFW.GLFW_KEY_G), PACK = key("backpack", GLFW.GLFW_KEY_B);
    private static final int SCAN = 14;
    /** The chestplate, as a slot of the inventory. */
    private static final int CHEST = 38;

    private record Ore(Component name, BlockPos at, double distance) {}
    private static List<Ore> ores = List.of();

    private ClientGear() {}

    // For the client demo

    public static String seen() { return ores.toString(); }

    /** What one of our screens says at the bottom. */
    public static String message(Screen screen) { return screen instanceof VibeScreen s ? s.message.getString() : ""; }

    public static Screen screen(String name) {
        return switch (name) {
            case "setup" -> new SetupScreen();
            case "connections" -> new ConnectionsScreen(null);
            case "settings" -> new SettingsScreen(null);
            case "navigator" -> new NavigatorScreen();
            case "chat" -> ClaudeChatScreen.sample(false);
            case "picker" -> ClaudeChatScreen.sample(true);
            case "models" -> new ModelScreen(new SetupScreen(), Stream.of("opus", "sonnet", "haiku").map(m -> new ModelInfo(m, m, new Capabilities())).toList(), "opus", m -> { });
            default -> new GearScreen(null);
        };
    }

    private static KeyMapping key(String name, int code) { return new KeyMapping("key.vibecraft." + name, code, "VibeCraft"); }

    static void init(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> { for (KeyMapping k : List.of(MODE, VIBE, GEAR, PACK)) e.register(k); });
        modBus.addListener((RegisterMenuScreensEvent e) -> {
            e.register(Backpack.MENU.get(), BackpackScreen::new);
            e.register(VibeForge.MENU.get(), ForgeScreen::new);
        });
        modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> e.registerEntityRenderer(VibeRanged.BOLT.get(), BoltRenderer::new));
        modBus.addListener((RegisterGuiLayersEvent e) -> e.registerAboveAll(ResourceLocation.fromNamespaceAndPath("vibecraft", "helmet"), ClientGear::hud));
        modBus.addListener((RegisterClientExtensionsEvent e) -> e.registerItem(new VibeArmorModel.Extension(), VibeGear.HELMET.get(), VibeGear.CHESTPLATE.get(), VibeGear.LEGGINGS.get(), VibeGear.BOOTS.get()));
        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(ClientGear::models));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick());
    }

    private static void models() {
        var bow = VibeRanged.BOW.get();
        ItemProperties.register(bow, ResourceLocation.withDefaultNamespace("pull"), (s, l, u, i) -> u == null || u.getUseItem() != s ? 0 : (s.getUseDuration(u) - u.getUseItemRemainingTicks()) / 10f);
        ItemProperties.register(bow, ResourceLocation.withDefaultNamespace("pulling"), (s, l, u, i) -> u != null && u.isUsingItem() && u.getUseItem() == s ? 1 : 0);
        ItemProperties.register(VibeShield.SHIELD.get(), ResourceLocation.withDefaultNamespace("blocking"), (s, l, u, i) -> u != null && u.isUsingItem() && u.getUseItem() == s ? 1 : 0);
        ItemProperties.register(Navigator.COMPASS.get(), ResourceLocation.withDefaultNamespace("angle"), new CompassItemPropertyFunction((level, s, e) -> {
            var t = Navigator.places(s).target();
            return t != null ? t.pos() : GlobalPos.of(level.dimension(), level.getSharedSpawnPos());
        }));
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null) { ores = List.of(); return; }
        while (MODE.consumeClick()) if (mc.screen == null) nextMode(p);
        while (VIBE.consumeClick()) if (mc.screen == null && VibeGear.wearsFullSet(p)) send(CHEST, "vibe_mode");
        while (GEAR.consumeClick()) if (mc.screen == null) mc.setScreen(new GearScreen(null));
        while (PACK.consumeClick()) if (mc.screen == null) PacketDistributor.sendToServer(new Navigator.Action("backpack", 0, ""));
        if (p.tickCount % 20 == 0 && !mc.isPaused()) ores = VibeMode.scan(p).equals("creatures_ores") ? findOres(p) : List.of();
    }

    /** Of the item in the main hand, or else the other one. Sneaking changes its second ability. */
    private static void nextMode(Player p) {
        var held = Abilities.of(p.getMainHandItem());
        boolean off = held.isEmpty();
        var all = off ? Abilities.of(p.getOffhandItem()) : held;
        if (!all.isEmpty()) send(off ? Inventory.SLOT_OFFHAND : p.getInventory().selected, p.isShiftKeyDown() && all.size() > 1 ? all.get(1).id() : "");
    }

    private static void send(int slot, String ability) { PacketDistributor.sendToServer(new Abilities.Change(slot, ability, "")); }

    /** The nearest of each kind, at most three kinds. */
    private static List<Ore> findOres(Player p) {
        Map<Block, BlockPos> nearest = new HashMap<>();
        BlockPos me = p.blockPosition();
        for (BlockPos b : BlockPos.betweenClosed(me.offset(-SCAN, -SCAN, -SCAN), me.offset(SCAN, SCAN, SCAN))) {
            var s = p.level().getBlockState(b);
            if (s.isAir() || !s.is(Tags.Blocks.ORES)) continue;
            BlockPos old = nearest.get(s.getBlock());
            if (old == null || old.distSqr(me) > b.distSqr(me)) nearest.put(s.getBlock(), b.immutable());
        }
        return nearest.entrySet().stream().map(e -> new Ore(e.getKey().getName(), e.getValue(), Math.sqrt(e.getValue().distSqr(me)))).sorted(Comparator.comparingDouble(Ore::distance)).limit(3).toList();
    }

    /** Called by the mixin: creatures the helmet marks, for its wearer only. */
    public static boolean marks(Entity e) {
        Player p = Minecraft.getInstance().player;
        return p != null && e != p && e instanceof LivingEntity && e.distanceToSqr(p) < 48 * 48 && VibeMode.scan(p).startsWith("creatures");
    }

    private static void hud(GuiGraphics g, DeltaTracker time) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen() || mc.screen instanceof VibeScreen || !VibeMode.hud(p)) return;
        var font = mc.font;
        boolean active = VibeMode.isActive(p);
        int x = 6, y = 6;
        // Three short lines at most: the state, what the item in the hand is set to, and where you are.
        double speed = SupermanFlight.speed();
        Style.dot(g, x, y + 3, active ? Style.CYAN : Style.FAINT);
        String state = VibeScreen.text(active ? "hud.active" : VibeGear.wearsFullSet(p) ? "hud.ready" : "hud.partial").getString();
        g.drawString(font, state + (speed > 0 ? "  " + Math.round(speed * 20) + " m/s" : p.getAbilities().flying ? "  " + VibeScreen.text("hud.flying").getString() : ""), x + 8, y, active ? Style.TEXT : Style.DIM, true);
        var held = Abilities.of(p.getMainHandItem());
        if (!held.isEmpty()) {
            var a = held.getFirst();
            String value = Abilities.get(p.getMainHandItem(), a.id());
            y += 10;
            g.drawString(font, value.equals("on") || value.equals("off") ? a.title().copy().append(": ").append(a.title(value)) : a.title(value), x + 8, y, Style.BLUE, true);
        }
        g.drawString(font, p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ() + "  " + p.getDirection().getName().substring(0, 1).toUpperCase(Locale.ROOT), x + 8, y + 10, Style.DIM, true);
        for (int i = 0; i < ores.size(); i++) g.drawString(font, describe(ores.get(i), p), x + 8, y + 20 + i * 10, Style.DIM, true);
    }

    /** With an arrow relative to where the player looks. */
    private static Component describe(Ore o, Player p) {
        int dy = o.at.getY() - p.getBlockY();
        double turn = Mth.wrapDegrees(Math.toDegrees(Math.atan2(o.at.getZ() + 0.5 - p.getZ(), o.at.getX() + 0.5 - p.getX())) - 90 - p.getYRot());
        char arrow = "↑↗→↘↓↙←↖".charAt(Math.floorMod((int) Math.round(turn / 45), 8));
        return Component.literal(arrow + " ").append(o.name).append(" " + (int) o.distance + " m" + (dy == 0 ? "" : dy > 0 ? " ▲" + dy : " ▼" + -dy));
    }

    /** A glowing dart: a bright core inside a soft shell. */
    private static final class BoltRenderer extends EntityRenderer<VibeRanged.Bolt> {
        BoltRenderer(EntityRendererProvider.Context c) { super(c); }
        @Override public ResourceLocation getTextureLocation(VibeRanged.Bolt b) { return ResourceLocation.withDefaultNamespace("textures/misc/white.png"); }
        @Override protected int getBlockLightLevel(VibeRanged.Bolt b, BlockPos p) { return 15; }

        @Override public void render(VibeRanged.Bolt b, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            var v = b.getDeltaMovement();
            if (v.lengthSqr() < 1e-6) return;
            int color = switch (b.kind()) { case ENERGY -> 0x2FB8FF; case EXPLOSIVE -> 0xFF3B52; case TELEPORT -> 0x8F6BFF; case LIGHTNING -> 0xBFE8FF; case PIERCING -> 0x3EE8D0; };
            pose.pushPose();
            pose.translate(0, b.getBbHeight() / 2, 0);
            pose.mulPose(Axis.YP.rotation((float) Math.atan2(v.x, v.z)));
            pose.mulPose(Axis.XP.rotation((float) -Math.atan2(v.y, v.horizontalDistance())));
            var out = buffers.getBuffer(RenderType.lightning());
            box(pose, out, 0.05f, 0.7f, 0xFFFFFF, 255);
            box(pose, out, 0.12f, 0.95f, color, 130);
            pose.popPose();
            super.render(b, yaw, partial, pose, buffers, LightTexture.FULL_BRIGHT);
        }

        private static void box(PoseStack pose, VertexConsumer out, float r, float l, int rgb, int alpha) {
            float[][] c = {{-r, -r, -l}, {r, -r, -l}, {r, r, -l}, {-r, r, -l}, {-r, -r, l}, {r, -r, l}, {r, r, l}, {-r, r, l}};
            for (int[] f : new int[][]{{3, 2, 1, 0}, {4, 5, 6, 7}, {0, 1, 5, 4}, {2, 3, 7, 6}, {1, 2, 6, 5}, {3, 0, 4, 7}})
                for (int i : f) out.addVertex(pose.last(), c[i][0], c[i][1], c[i][2]).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha);
        }
    }
}
