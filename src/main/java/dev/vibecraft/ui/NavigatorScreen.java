package dev.vibecraft.ui;

import dev.vibecraft.item.Navigator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Places remembered by the World Navigator. */
final class NavigatorScreen extends VibeScreen {
    private static final int ROWS = 7;
    private EditBox name;
    private int first, structure;
    private Navigator.Places shown;

    NavigatorScreen() { super(null, "navigator"); }

    private static Navigator.Places places() {
        var p = Minecraft.getInstance().player;
        ItemStack s = p.getMainHandItem().is(Navigator.COMPASS) ? p.getMainHandItem() : p.getOffhandItem();
        return Navigator.places(s);
    }

    private static void send(String what, int index, String text) { PacketDistributor.sendToServer(new Navigator.Action(what, index, text)); }

    @Override protected void build(int x, int y, int width) {
        shown = places();
        String typed = name == null ? "" : name.getValue();
        name = field(x, y, width - 84, "navigator.name", typed, 32);
        name.setHint(text("navigator.name"));
        button(x + width - 78, y, 78, Style.GREEN, () -> text("navigator.add"), () -> { send("add", 0, name.getValue()); name.setValue(""); });
        first = Math.clamp(first, 0, Math.max(0, shown.points().size() - ROWS));
        for (int r = 0; r < ROWS && first + r < shown.points().size(); r++) {
            int i = first + r, ry = y + 26 + r * 20;
            button(x + width - 126, ry, 50, i == shown.selected() ? Style.VIOLET : Style.BLUE, () -> text(i == places().selected() ? "navigator.shown" : "navigator.show"), () -> send("select", i, ""));
            button(x + width - 74, ry, 52, Style.BLUE, () -> text("navigator.go"), () -> { send("go", i, ""); onClose(); });
            button(x + width - 20, ry, 20, Style.RED, () -> Component.literal("×"), () -> send("remove", i, ""));
        }
        int by = top + h - 26, bw = (width - 12) / 4;
        button(x, by, bw, Style.VIOLET, () -> text("navigator.back"), () -> { send("back", 0, ""); onClose(); }).active = shown.back().isPresent();
        button(x + bw + 4, by, bw, Style.VIOLET, () -> text("navigator.death"), () -> { send("death", 0, ""); onClose(); });
        button(x + 2 * (bw + 4), by, bw, Style.BLUE, () -> Component.translatable("structure.vibecraft." + Navigator.STRUCTURES.get(structure)), () -> structure = (structure + 1) % Navigator.STRUCTURES.size());
        button(x + 3 * (bw + 4), by, width - 3 * (bw + 4), Style.GREEN, () -> text("navigator.find"), () -> { send("find", 0, Navigator.STRUCTURES.get(structure)); message = text("navigator.searching"); });
    }

    /** The compass changes on the server; show it as soon as it arrives. */
    @Override public void tick() { if (!places().equals(shown)) { message = Component.empty(); refresh(); } }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) { first -= (int) Math.signum(dy); refresh(); return true; }

    @Override protected void paint(GuiGraphics g, int mx, int my) {
        int x = left + 10, y = top + 56;
        if (shown.points().isEmpty()) wrap(g, text("navigator.empty"), x, y + 6, w - 20, Style.DIM);
        for (int r = 0; r < ROWS && first + r < shown.points().size(); r++) {
            var p = shown.points().get(first + r);
            var b = p.pos().pos();
            boolean here = p.pos().dimension() == minecraft.level.dimension();
            g.drawString(font, fit(p.name(), 100), x, y + r * 20 + 1, first + r == shown.selected() ? Style.BLUE : Style.TEXT, false);
            g.drawString(font, fit(here ? b.getX() + " " + b.getY() + " " + b.getZ() + " · " + (int) Math.sqrt(b.distToCenterSqr(minecraft.player.position())) + " m" : p.pos().dimension().location().getPath(), w - 156), x, y + r * 20 + 10, Style.DIM, false);
        }
    }
}
