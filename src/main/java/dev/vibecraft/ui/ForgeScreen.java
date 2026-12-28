package dev.vibecraft.ui;

import dev.vibecraft.item.VibeForge;
import dev.vibecraft.item.VibeItems;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;

/** The Vibe Forge: recipes on the left, what they need on the right, strengthening below. */
final class ForgeScreen extends AbstractContainerScreen<VibeForge.Menu> {
    private static final int COLUMNS = 5, ROWS = 5;
    private List<RecipeHolder<VibeForge.Forging>> recipes = List.of();
    private int selected, first;

    ForgeScreen(VibeForge.Menu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 234;
        imageHeight = 222;
        inventoryLabelX = 36;
        inventoryLabelY = 130;
    }

    @Override protected void init() {
        super.init();
        recipes = VibeForge.recipes(minecraft.level);
        addRenderableWidget(new Style.Button(leftPos + 116, topPos + 94, 110, 16, Style.BLUE, () -> VibeScreen.text("forge.make"), () -> { if (selected < recipes.size()) press(selected); }));
        addRenderableWidget(new Style.Button(leftPos + 116, topPos + 116, 84, 16, Style.QUIET, this::upgrade, () -> press(VibeForge.UPGRADE)));
        addRenderableWidget(new Style.Button(leftPos + 202, topPos + 2, 26, 11, Style.QUIET, () -> Component.literal("⚙"), () -> minecraft.setScreen(new GearScreen(null))));
    }

    private void press(int id) { minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id); }

    private Component upgrade() {
        ItemStack s = menu.gear();
        if (s.isEmpty()) return VibeScreen.text("forge.strengthen");
        return VibeForge.power(s) >= VibeForge.MOST_POWER ? VibeScreen.text("forge.strongest") : VibeScreen.text("forge.cost", VibeForge.cost(s));
    }

    private int at(double mx, double my) {
        int c = (int) Math.floor((mx - leftPos - 8) / 20), r = (int) Math.floor((my - topPos - 20) / 20), i = (first + r) * COLUMNS + c;
        return c >= 0 && c < COLUMNS && r >= 0 && r < ROWS && i < recipes.size() ? i : -1;
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        int i = at(mx, my);
        if (i < 0) return super.mouseClicked(mx, my, button);
        selected = i;
        return true;
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        first = Math.clamp(first - (int) Math.signum(dy), 0, Math.max(0, (recipes.size() + COLUMNS - 1) / COLUMNS - ROWS));
        return true;
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        BackpackScreen.frame(g, this, leftPos, topPos, imageWidth, imageHeight);
        Inventory inv = minecraft.player.getInventory();
        for (int i = first * COLUMNS; i < Math.min(recipes.size(), (first + ROWS) * COLUMNS); i++) {
            int x = leftPos + 8 + i % COLUMNS * 20, y = topPos + 20 + (i / COLUMNS - first) * 20;
            var r = recipes.get(i).value();
            Style.round(g, x, y, 19, 19, i == selected ? Style.BLUE : r.affordable(inv) ? Style.mix(Style.LINE, Style.GREEN, 0.6f) : Style.LINE);
            g.fill(x + 1, y + 1, x + 18, y + 18, Style.SLOT);
            g.renderItem(r.result(), x + 1, y + 1);
        }
        if (selected >= recipes.size()) return;
        var r = recipes.get(selected).value();
        int x = leftPos + 116, y = topPos + 20;
        g.drawString(font, font.plainSubstrByWidth(r.result().getHoverName().getString(), 110), x, y, Style.TEXT, false);
        for (int i = 0; i < r.ingredients().size(); i++) {
            var need = r.ingredients().get(i);
            ItemStack[] options = need.ingredient().getItems();
            int ix = x + i % 2 * 56, iy = y + 13 + i / 2 * 18, have = VibeForge.Forging.count(inv, need);
            if (options.length > 0) g.renderItem(options[(int) (System.currentTimeMillis() / 1000 % options.length)], ix, iy);
            g.drawString(font, Math.min(have, 999) + "/" + need.count(), ix + 18, iy + 5, have >= need.count() || minecraft.player.isCreative() ? Style.GREEN : Style.RED, false);
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, 8, 4, Style.TEXT, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, Style.DIM, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        renderTooltip(g, mx, my);
        int i = at(mx, my);
        if (i >= 0) g.renderTooltip(font, recipes.get(i).value().result(), mx, my);
        else if (selected < recipes.size()) {
            var needs = recipes.get(selected).value().ingredients();
            for (int n = 0; n < needs.size(); n++) if (isHovering(116 + n % 2 * 56, 33 + n / 2 * 18, 16, 16, mx, my) && needs.get(n).ingredient().getItems().length > 0) g.renderTooltip(font, needs.get(n).ingredient().getItems()[0], mx, my);
        }
        if (isHovering(204, 116, 16, 16, mx, my) && menu.gear().isEmpty()) g.renderTooltip(font, font.split(VibeScreen.text("forge.slot", VibeItems.CELL.get().getDescription()), 170), mx, my);
    }
}
