package dev.vibecraft.ui;

import dev.vibecraft.item.Abilities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Equipment information and ability configuration for every VibeCraft item the player carries. */
final class GearScreen extends VibeScreen {
    private final List<Integer> slots = new ArrayList<>();
    private int slot = -1;

    GearScreen(net.minecraft.client.gui.screens.Screen parent) {
        super(parent, "gear");
        var inv = Minecraft.getInstance().player.getInventory();
        for (int i : new int[]{39, 38, 37, 36, inv.selected, 40}) add(inv.getItem(i), i);
        for (int i = 0; i < 36; i++) add(inv.getItem(i), i);
        if (!Abilities.of(inv.getSelected()).isEmpty()) slot = inv.selected;
        else if (!slots.isEmpty()) slot = slots.getFirst();
    }

    private void add(ItemStack s, int i) { if (!Abilities.of(s).isEmpty() && !slots.contains(i) && slots.size() < 21) slots.add(i); }

    private ItemStack stack() { return slot < 0 ? ItemStack.EMPTY : minecraft.player.getInventory().getItem(slot); }

    @Override protected void build(int x, int y, int width) {
        for (int n = 0; n < slots.size(); n++) {
            int s = slots.get(n);
            addRenderableWidget(new Style.Button(x + n % 3 * 22, y + n / 3 * 22, 20, 20, s == slot ? Style.BLUE : Style.QUIET, Component::empty, () -> { slot = s; refresh(); }));
        }
        var all = Abilities.of(stack());
        int rx = x + 76, rw = width - 76, column = (rw - 6) / 2;
        for (int n = 0; n < all.size(); n++) {
            var a = all.get(n);
            button(rx + n % 2 * (column + 6), y + 104 + n / 2 * 21, column, Style.QUIET, () -> {
                String v = Abilities.get(stack(), a.id());
                return a.title().copy().append(": ").append(a.title(v));
            }, () -> PacketDistributor.sendToServer(new Abilities.Change(slot, a.id(), "")));
        }
    }

    @Override protected void paint(GuiGraphics g, int mx, int my) {
        int x = left + 10, y = top + 30, rx = x + 76, rw = w - 96;
        if (slots.isEmpty()) { wrap(g, text("gear.none"), x, y + 4, w - 20, Style.DIM); return; }
        ItemStack s = stack();
        if (s.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(rx, y, 0);
        g.pose().scale(2, 2, 1);
        Style.round(g, -1, -1, 18, 18, Style.SLOT);
        g.renderItem(s, 0, 0);
        g.pose().popPose();
        g.drawString(font, fit(s.getHoverName().getString(), rw - 40), rx + 40, y + 4, Style.TEXT, false);
        g.drawString(font, text("gear.keys", ClientGear.MODE.getTranslatedKeyMessage(), ClientGear.VIBE.getTranslatedKeyMessage()), rx + 40, y + 17, Style.DIM, false);
        wrap(g, Component.translatable("info.vibecraft." + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath()), rx, y + 38, rw, Style.DIM);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        for (int n = 0; n < slots.size(); n++) g.fill(left + 11 + n % 3 * 22, top + 31 + n / 3 * 22, left + 29 + n % 3 * 22, top + 49 + n / 3 * 22, Style.SLOT);
        for (int n = 0; n < slots.size(); n++) g.renderItem(minecraft.player.getInventory().getItem(slots.get(n)), left + 12 + n % 3 * 22, top + 32 + n / 3 * 22);
    }
}
