package dev.vibecraft.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.function.Supplier;

/** Shared look of the VibeCraft screens: midnight glass, electric blue and violet light, red for danger and power. */
final class Style {
    static final int BLUE = 0xFF2FB8FF, VIOLET = 0xFF8F6BFF, RED = 0xFFFF3B52, GREEN = 0xFF3EE8A0, TEXT = 0xFFE9F1FB, DIM = 0xFF8497B4, EDGE = 0xFF22304D, GLASS = 0xE8070B16, RAISED = 0xFF111A2E, MINE = 0xFF0F3357;

    private Style() {}

    static String spinner() { return new String[]{"✶", "✷", "✸", "✹", "✸", "✷"}[(int) (System.currentTimeMillis() / 160 % 6)]; }

    /** Filled rectangle with its corner pixels cut off. */
    static void round(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + 1, color);
        g.fill(x, y + 1, x + w, y + h - 1, color);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        round(g, x - 1, y - 1, w + 2, h + 2, EDGE);
        round(g, x, y, w, h, GLASS);
        energyLine(g, x + 1, y - 1, w - 2);
    }

    /** Blue to violet, slowly moving. */
    static void energyLine(GuiGraphics g, int x, int y, int w) {
        for (int i = 0; i < w; i += 2) g.fill(x + i, y, Math.min(x + i + 2, x + w), y + 1, mix(BLUE, VIOLET, 0.5f + 0.5f * Mth.sin(i * 0.03f - System.currentTimeMillis() / 700f)));
    }

    /** @param p 0 to 1, or negative for "busy, but no number" */
    static void bar(GuiGraphics g, int x, int y, int w, float p) {
        g.fill(x, y, x + w, y + 2, EDGE);
        if (p >= 0) for (int i = 0; i < w * p; i += 2) g.fill(x + i, y, x + Math.min(i + 2, w), y + 2, mix(BLUE, VIOLET, i / (float) w));
        else {
            int s = w / 4, at = (int) ((System.currentTimeMillis() / 8) % (w + s)) - s;
            g.fill(x + Math.max(0, at), y, x + Math.min(w, at + s), y + 2, BLUE);
        }
    }

    static int mix(int a, int b, float t) {
        int r = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) r |= (int) Mth.lerp(t, a >> s & 255, b >> s & 255) << s;
        return r;
    }

    /** Small original symbols for the AI providers, one string per row. */
    private static final java.util.Map<String, String[]> ICONS = java.util.Map.of(
            "anthropic", new String[]{"....#....", ".#..#..#.", "..#.#.#..", "...###...", "####.####", "...###...", "..#.#.#..", ".#..#..#.", "....#...."},
            "openai", new String[]{"..#####..", ".#.....#.", "#..###..#", "#.#...#.#", "#.#.#.#.#", "#.#...#.#", "#..###..#", ".#.....#.", "..#####.."},
            "gemini", new String[]{"....#....", "....#....", "...###...", "..#####..", "#########", "..#####..", "...###...", "....#....", "....#...."},
            "ollama", new String[]{".#.....#.", ".##...##.", ".#######.", "##.###.##", "#########", "###...###", "####.####", ".#######.", "..#...#.."},
            "lmstudio", new String[]{"#########", "#.......#", "#.#.....#", "#..#....#", "#.#..##.#", "#.......#", "#########", "...###...", "..#####.."},
            "custom", new String[]{"..#...#..", "..#...#..", ".#######.", ".#######.", ".#######.", "..#####..", "....#....", "....#....", "....#####"},
            "claude-code", new String[]{"#########", "#.......#", "#.#.....#", "#..#....#", "#...#...#", "#..#....#", "#.#..##.#", "#.......#", "#########"});

    static void icon(GuiGraphics g, String id, int x, int y, int color) {
        String[] rows = ICONS.getOrDefault(id, ICONS.get("custom"));
        for (int r = 0; r < rows.length; r++) for (int c = 0; c < rows[r].length(); c++) if (rows[r].charAt(c) == '#') g.fill(x + c, y + r, x + c + 1, y + r + 1, mix(color, VIOLET, r / 14f));
    }

    static final class Button extends AbstractButton {
        private final Supplier<Component> label;
        private final Runnable action;
        final int accent;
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
            round(g, getX(), getY(), width, height, mix(EDGE, accent, glow));
            round(g, getX() + 1, getY() + 1, width - 2, height - 2, mix(RAISED, accent, glow * 0.25f));
            String text = font.plainSubstrByWidth(label.get().getString(), width - 4);
            g.drawString(font, text, getX() + (width - font.width(text)) / 2, getY() + (height - 8) / 2, mix(TEXT, accent, 0.25f + glow * 0.4f), false);
        }
    }
}
