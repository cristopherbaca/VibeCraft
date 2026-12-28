package dev.vibecraft.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

/** Frame shared by all VibeCraft screens: a panel with a title, buttons in our look, and work that does not freeze the game. */
abstract class VibeScreen extends Screen {
    protected final Screen parent;
    protected int left, top, w, h;
    /** Shown at the bottom. */
    protected volatile Component message = Component.empty();
    protected volatile boolean busy;
    private volatile Thread worker;

    VibeScreen(Screen parent, String title) {
        super(text(title));
        this.parent = parent;
    }

    static Component text(String key, Object... args) { return Component.translatable("gui.vibecraft." + key, args); }

    @Override
    protected void init() {
        w = Math.min(width - 12, 372);
        h = Math.min(height - 8, 248);
        left = (width - w) / 2;
        top = (height - h) / 2;
        addRenderableWidget(new Style.Button(left + w - 20, top + 5, 14, 14, Style.RED, () -> Component.literal("×"), this::onClose));
        build(left + 10, top + 30, w - 20);
    }

    /** Adds the widgets. Runs again after a resize or {@link #refresh}. */
    protected abstract void build(int x, int y, int width);

    protected Style.Button button(int x, int y, int width, int accent, Supplier<Component> label, Runnable action) {
        return addRenderableWidget(new Style.Button(x, y, width, 18, accent, label, action));
    }

    protected EditBox field(int x, int y, int width, String label, String value, int max) {
        EditBox b = addRenderableWidget(new EditBox(font, x + 5, y + 5, width - 10, 10, text(label)));
        b.setBordered(false);
        b.setMaxLength(max);
        b.setValue(value);
        return b;
    }

    /** Text fields are drawn without vanilla's border; this is ours. */
    private void drawFields(GuiGraphics g) {
        for (var c : children()) if (c instanceof EditBox b && b.visible) {
            Style.round(g, b.getX() - 5, b.getY() - 5, b.getWidth() + 10, 18, b.isFocused() ? Style.BLUE : Style.EDGE);
            Style.round(g, b.getX() - 4, b.getY() - 4, b.getWidth() + 8, 16, 0xFF0A1020);
        }
    }

    protected interface Job { Component run() throws Exception; }

    /** Runs slow work on its own thread, then shows its result and rebuilds the screen. */
    protected void work(Job job) {
        if (busy) return;
        busy = true;
        message = Component.empty();
        worker = Thread.ofPlatform().daemon().name("VibeCraft setup").start(() -> {
            Component result;
            try { result = job.run(); }
            catch (InterruptedException e) { return; }
            catch (dev.vibecraft.ai.AiException | java.io.IOException e) { result = Component.literal(String.valueOf(e.getMessage())); }
            catch (Exception e) {
                dev.vibecraft.mod.VibeCraft.LOGGER.error("Setup step failed", e);
                result = text("failed");
            }
            Component done = result;
            Minecraft.getInstance().execute(() -> { busy = false; message = done; refresh(); });
        });
    }

    protected void refresh() { if (minecraft != null && minecraft.screen == this) rebuildWidgets(); }

    @Override
    public void onClose() {
        if (worker != null) worker.interrupt();
        minecraft.setScreen(parent);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        if (minecraft.level == null) super.renderBackground(g, mx, my, partial);
        else g.fill(0, 0, width, height, 0x70030610);
        Style.panel(g, left, top, w, h);
        g.fill(left + 1, top + 1, left + w - 1, top + 24, 0x60142038);
        g.drawString(font, busy ? Style.spinner() : "◆", left + 9, top + 8, Style.BLUE, false);
        g.drawString(font, title, left + 22, top + 8, Style.TEXT, false);
        Style.energyLine(g, left, top + 24, w);
        drawFields(g);
        paint(g, mx, my);
        if (!message.getString().isEmpty()) {
            var rows = font.split(message, w - 24);
            int n = Math.min(rows.size(), 4), y = top + h - 6 - n * 10;
            Style.round(g, left + 6, y - 4, w - 12, n * 10 + 6, Style.RAISED);
            for (int i = 0; i < n; i++) g.drawString(font, rows.get(i), left + 12, y + i * 10, Style.TEXT, false);
        }
    }

    protected void paint(GuiGraphics g, int mx, int my) { }

    protected int wrap(GuiGraphics g, Component c, int x, int y, int width, int color) {
        for (var row : font.split(c, width)) { g.drawString(font, row, x, y, color, false); y += 10; }
        return y;
    }

    /** Cuts text that does not fit. */
    protected String fit(String s, int width) { return font.width(s) <= width ? s : font.plainSubstrByWidth(s, width - 6) + "…"; }
}
