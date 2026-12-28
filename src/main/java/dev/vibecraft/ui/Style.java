package dev.vibecraft.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.function.Supplier;

/** The interface's design tokens and basic shapes. Explained in docs/DESIGN_SYSTEM.md: nearly black, thin lines, one accent at a time. */
final class Style {
    static final int BASE = 0xFF08090B, SURFACE = 0xFF101216, RAISED = 0xFF15181E, HOVER = 0xFF1C2028, LINE = 0xFF20242C, LINE_STRONG = 0xFF333946;
    static final int TEXT = 0xFFE8EAF0, DIM = 0xFF858B98, FAINT = 0xFF5A606C;
    static final int BLUE = 0xFF398BFF, CYAN = 0xFF33D9FF, VIOLET = 0xFF8968FF, GREEN = 0xFF4FB58A, AMBER = 0xFFD6A34A, RED = 0xFFD9565F;
    /** Behind items. Lighter than the panels, because the equipment itself is dark. */
    static final int SLOT = 0xFF3A414E;
    /** Behind a selected row. */
    static final int SELECTED = 0xFF111C2E;
    /** The accent of a button that is not the main action. */
    static final int QUIET = DIM;

    private Style() {}

    /** Filled rectangle with its corner pixels cut off. */
    static void round(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + 1, color);
        g.fill(x, y + 1, x + w, y + h - 1, color);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
    }

    /** A filled box with a one pixel border. */
    static void box(GuiGraphics g, int x, int y, int w, int h, int fill, int border) {
        round(g, x, y, w, h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) { box(g, x - 1, y - 1, w + 2, h + 2, BASE, LINE); }

    static void divider(GuiGraphics g, int x, int y, int w) { g.fill(x, y, x + w, y + 1, LINE); }

    /** The signature: three status lights. While something runs, a light travels through them. */
    static void triad(GuiGraphics g, int x, int y, boolean working) {
        int[] colors = {CYAN, BLUE, VIOLET};
        int lit = (int) (System.currentTimeMillis() / 220 % 4);
        for (int i = 0; i < 3; i++) g.fill(x + i * 4, y, x + i * 4 + 2, y + 2, !working || i == lit ? colors[i] : mix(BASE, colors[i], 0.35f));
    }

    /** A status dot, three pixels wide. */
    static void dot(GuiGraphics g, int x, int y, int color) { g.fill(x + 1, y, x + 2, y + 3, color); g.fill(x, y + 1, x + 3, y + 2, color); g.fill(x, y, x + 3, y + 3, color & 0x60FFFFFF); }

    /** @param p 0 to 1, or negative for "busy, but no number" */
    static void bar(GuiGraphics g, int x, int y, int w, float p) {
        g.fill(x, y, x + w, y + 1, LINE);
        if (p >= 0) g.fill(x, y, x + (int) (w * Math.min(1, p)), y + 1, CYAN);
        else {
            int s = w / 5, at = (int) ((System.currentTimeMillis() / 10) % (w + s)) - s;
            g.fill(x + Math.max(0, at), y, x + Math.min(w, at + s), y + 1, CYAN);
        }
    }

    static void center(GuiGraphics g, Component text, int x, int y, int color) {
        var font = Minecraft.getInstance().font;
        g.drawString(font, text, x - font.width(text) / 2, y, color, false);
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
        for (int r = 0; r < rows.length; r++) for (int c = 0; c < rows[r].length(); c++) if (rows[r].charAt(c) == '#') g.fill(x + c, y + r, x + c + 1, y + r + 1, color);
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
            boolean over = isHoveredOrFocused() && active;
            glow = Mth.lerp(0.35f, glow, over ? 1 : 0);
            var font = Minecraft.getInstance().font;
            boolean main = accent != QUIET && accent != RED;
            box(g, getX(), getY(), width, height, active ? mix(RAISED, HOVER, glow) : SURFACE, !active ? LINE : main ? mix(mix(LINE, accent, 0.55f), accent, glow) : mix(LINE, accent == RED ? RED : LINE_STRONG, glow));
            String text = font.plainSubstrByWidth(label.get().getString(), width - 4);
            int color = !active ? FAINT : main ? mix(accent, TEXT, 0.35f + 0.4f * glow) : accent == RED ? mix(DIM, RED, glow) : mix(mix(DIM, TEXT, 0.55f), TEXT, glow);
            g.drawString(font, text, getX() + (width - font.width(text)) / 2, getY() + (height - 8) / 2, color, false);
        }
    }
}
