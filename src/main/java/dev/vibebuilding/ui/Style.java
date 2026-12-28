package dev.vibebuilding.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.function.Supplier;

/** Shared look of the VibeBuilding screens: black glass, teal and pink light. */
final class Style {
    static final int TEAL = 0xFF3CE1C3, PINK = 0xFFFF1493, ORANGE = 0xFFD97757, TEXT = 0xFFECEFF4, DIM = 0xFF8B93A3, GLASS = 0xD80B0C12, RAISED = 0xFF1A1D27, MINE = 0xFF14433C;

    private Style() {}

    static String spinner() { return new String[]{"✶", "✷", "✸", "✹", "✸", "✷"}[(int) (System.currentTimeMillis() / 160 % 6)]; }

    /** Filled rectangle with its corner pixels cut off. */
    static void round(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + 1, color);
        g.fill(x, y + 1, x + w, y + h - 1, color);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        round(g, x - 1, y - 1, w + 2, h + 2, 0xFF2A2F3D);
        round(g, x, y, w, h, GLASS);
        rainbowLine(g, x + 1, y - 1, w - 2);
    }

    /** Teal to pink, slowly moving. */
    static void rainbowLine(GuiGraphics g, int x, int y, int w) {
        for (int i = 0; i < w; i += 2) g.fill(x + i, y, Math.min(x + i + 2, x + w), y + 1, mix(TEAL, PINK, 0.5f + 0.5f * Mth.sin(i * 0.03f - System.currentTimeMillis() / 700f)));
    }

    /** @param p 0 to 1, or negative for "busy, but no number" */
    static void bar(GuiGraphics g, int x, int y, int w, float p) {
        g.fill(x, y, x + w, y + 2, 0xFF2A2F3D);
        if (p >= 0) for (int i = 0; i < w * p; i += 2) g.fill(x + i, y, x + Math.min(i + 2, w), y + 2, mix(TEAL, PINK, i / (float) w));
        else {
            int s = w / 4, at = (int) ((System.currentTimeMillis() / 8) % (w + s)) - s;
            g.fill(x + Math.max(0, at), y, x + Math.min(w, at + s), y + 2, TEAL);
        }
    }

    static int mix(int a, int b, float t) {
        int r = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) r |= (int) Mth.lerp(t, a >> s & 255, b >> s & 255) << s;
        return r;
    }

    static final class Button extends AbstractButton {
        private final Supplier<Component> label;
        private final Runnable action;
        private final int accent;
        private float glow;

        Button(int x, int y, int w, int h, int accent, Supplier<Component> label, Runnable action) {
            super(x, y, w, h, label.get());
            this.label = label;
            this.action = action;
            this.accent = accent;
        }

        @Override public void onPress() { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            glow = Mth.lerp(0.25f, glow, isHoveredOrFocused() && active ? 1 : 0);
            var font = Minecraft.getInstance().font;
            round(g, getX(), getY(), width, height, mix(0xFF2A2F3D, accent, glow));
            round(g, getX() + 1, getY() + 1, width - 2, height - 2, mix(RAISED, accent, glow * 0.25f));
            String text = font.plainSubstrByWidth(label.get().getString(), width - 4);
            g.drawString(font, text, getX() + (width - font.width(text)) / 2, getY() + (height - 8) / 2, mix(TEXT, accent, 0.25f + glow * 0.4f), false);
        }
    }
}
