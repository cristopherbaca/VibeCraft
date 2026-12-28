package dev.vibecraft.ui;

import dev.vibecraft.item.Backpack;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** One page of the backpack over the inventory. */
final class BackpackScreen extends AbstractContainerScreen<Backpack.Menu> {
    BackpackScreen(Backpack.Menu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 196;
        imageHeight = 222;
        inventoryLabelY = 129;
    }

    @Override protected void init() {
        super.init();
        for (int i = 0; i < Backpack.PAGES; i++) {
            int page = i;
            addRenderableWidget(new Style.Button(leftPos + 174, topPos + 18 + i * 13, 16, 12, Style.BLUE, () -> Component.literal((menu.page() == page ? "›" : "") + (page + 1)), () -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, page)));
        }
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) { frame(g, this, leftPos, topPos, imageWidth, imageHeight); }

    /** Panel and slots in our look, for any container. */
    static void frame(GuiGraphics g, AbstractContainerScreen<?> s, int x, int y, int w, int h) {
        Style.panel(g, x, y, w, h);
        Style.energyLine(g, x, y + 14, w);
        for (var slot : s.getMenu().slots) {
            Style.round(g, x + slot.x - 1, y + slot.y - 1, 18, 18, Style.EDGE);
            g.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, 0xFF0A1020);
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, 8, 4, Style.TEXT, false);
        g.drawString(font, playerInventoryTitle, 8, inventoryLabelY, Style.DIM, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) { super.render(g, mx, my, partial); renderTooltip(g, mx, my); }
}
