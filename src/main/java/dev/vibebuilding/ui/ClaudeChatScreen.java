package dev.vibebuilding.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The conversation with Claude, docked at the side so the building stays in view. The game keeps running behind it. */
public final class ClaudeChatScreen extends Screen {
    private record Line(boolean mine, String text, long at) {}

    private static final int MAX_LINES = 200;
    private static final String[] IDEAS = {"cottage", "tower", "bridge", "ship", "surprise"}, SPEEDS = {"instant", "normal", "cinematic"};
    private static final List<Line> LINES = new ArrayList<>();
    private static String status = "", draft = "";
    private static int speed = 1;

    private final List<Style.Button> ideas = new ArrayList<>();
    private EditBox input;
    private Style.Button stop, undo;
    private int left, top, w, h, scroll, contentHeight;

    public ClaudeChatScreen() { super(Component.literal("VibeBuilding")); }

    static String status() { return status; }

    static void receive(ChatPayload p) {
        Minecraft mc = Minecraft.getInstance();
        switch (p.kind()) {
            case ChatPayload.STATUS -> status = p.text();
            case ChatPayload.OPEN -> {
                setSpeed(p.text());
                mc.setScreen(new ClaudeChatScreen());
            }
            case ChatPayload.SPEED -> setSpeed(p.text());
            default -> {
                add(new Line(false, p.text(), System.currentTimeMillis()));
                if (!(mc.screen instanceof ClaudeChatScreen) && mc.player != null)
                    mc.player.displayClientMessage(Component.literal("[Claude] ").withStyle(ChatFormatting.GOLD).append(Component.literal(p.text()).withStyle(ChatFormatting.WHITE)), false);
            }
        }
    }

    private static void setSpeed(String name) { for (int i = 0; i < SPEEDS.length; i++) if (SPEEDS[i].equals(name)) speed = i; }

    /** Conversations belong to one world. */
    static void reset() { LINES.clear(); status = ""; draft = ""; }

    private static void add(Line l) {
        LINES.add(l);
        if (LINES.size() > MAX_LINES) LINES.removeFirst();
        if (Minecraft.getInstance().screen instanceof ClaudeChatScreen s) s.scroll = 0;
    }

    private static Component text(String key) { return Component.translatable("gui.vibebuilding." + key); }

    @Override
    protected void init() {
        w = Math.clamp((int) (width * 0.4), Math.min(180, width - 12), 280);
        h = height - 12;
        left = width - w - 6;
        top = 6;
        int y = top + h - 44, bw = (w - 12 - 9) / 4;
        input = addRenderableWidget(new EditBox(font, left + 12, y + 6, w - 60, 12, text("message")));
        input.setBordered(false);
        input.setMaxLength(8000);
        input.setHint(text("hint").copy().withStyle(ChatFormatting.DARK_GRAY));
        input.setValue(draft);
        input.setResponder(s -> draft = s);
        setInitialFocus(input);
        addRenderableWidget(new Style.Button(left + w - 42, y, 36, 18, Style.TEAL, () -> text("send"), this::send));
        y += 23;
        stop = addRenderableWidget(new Style.Button(left + 6, y, bw, 15, Style.PINK, () -> text("stop"), () -> command("cancel")));
        undo = addRenderableWidget(new Style.Button(left + 9 + bw, y, bw, 15, Style.ORANGE, () -> text("undo"), () -> command("undo")));
        addRenderableWidget(new Style.Button(left + 12 + bw * 2, y, bw, 15, Style.TEAL, () -> text("speed_" + SPEEDS[speed]), () -> { command("speed " + SPEEDS[(speed + 1) % 3]); }));
        addRenderableWidget(new Style.Button(left + 15 + bw * 3, y, bw, 15, Style.TEAL, () -> text("setup"), () -> command("setup")));
        ideas.clear();
        for (int i = 0; i < IDEAS.length; i++) {
            Component idea = text("idea_" + IDEAS[i]);
            ideas.add(addRenderableWidget(new Style.Button(left + 14, top + 78 + i * 20, w - 28, 17, i == IDEAS.length - 1 ? Style.PINK : Style.TEAL, () -> idea, () -> { input.setValue(idea.getString()); send(); })));
        }
    }

    private void command(String c) { minecraft.player.connection.sendCommand("claude " + c); }

    void send() {
        String text = input.getValue().strip();
        if (text.isEmpty()) return;
        add(new Line(true, text, System.currentTimeMillis()));
        input.setValue("");
        command("\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
    }

    /** Types and sends a message, as a player would. */
    public void demo(String text) { input.setValue(text); send(); }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && getFocused() == input) { send(); return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        boolean used = super.mouseClicked(x, y, button);
        setFocused(input); // keep typing after pressing a button
        return used;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.clamp(scroll + (int) (dy * 20), 0, Math.max(0, contentHeight - (h - 110)));
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void tick() {
        boolean busy = !status.isEmpty();
        stop.active = busy;
        undo.active = !busy;
        for (Style.Button b : ideas) b.visible = LINES.isEmpty() && !busy && b.getBottom() < top + h - 50;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        long now = System.currentTimeMillis();
        boolean busy = !status.isEmpty();
        Style.panel(g, left, top, w, h);
        g.fill(left + 1, top + 1, left + w - 1, top + 26, 0x60181C28);
        g.drawString(font, busy ? Style.spinner() : "✻", left + 8, top + 9, Style.ORANGE, false);
        g.drawString(font, "VibeBuilding", left + 20, top + 5, Style.TEXT, false);
        g.drawString(font, text(busy ? "working" : "ready"), left + 20, top + 15, busy ? Style.PINK : Style.TEAL, false);
        Style.rainbowLine(g, left, top + 26, w);

        int areaTop = top + 28, areaBottom = top + h - (busy ? 74 : 50), y = areaBottom + scroll, total = 0;
        g.enableScissor(left, areaTop, left + w, areaBottom);
        for (int i = LINES.size() - 1; i >= 0; i--) {
            Line l = LINES.get(i);
            List<FormattedCharSequence> rows = font.split(Component.literal(l.text), w - 44);
            int bh = rows.size() * 10 + 8, bw = rows.stream().mapToInt(font::width).max().orElse(0) + 12;
            y -= bh + 4;
            total += bh + 4;
            if (y > areaBottom || y + bh < areaTop) continue;
            int slide = (int) (14 * Math.pow(Math.max(0, 1 - (now - l.at) / 220.0), 2));
            int x = l.mine ? left + w - 8 - bw + slide : left + 8 - slide;
            Style.round(g, x, y, bw, bh, l.mine ? Style.MINE : Style.RAISED);
            g.fill(l.mine ? x + bw - 1 : x, y + 2, l.mine ? x + bw : x + 1, y + bh - 2, l.mine ? Style.TEAL : Style.ORANGE);
            for (int r = 0; r < rows.size(); r++) g.drawString(font, rows.get(r), x + 6, y + 5 + r * 10, Style.TEXT, false);
        }
        g.disableScissor();
        contentHeight = total;

        if (LINES.isEmpty() && !busy) {
            g.drawCenteredString(font, text("welcome"), left + w / 2, top + 44, Style.TEXT);
            g.drawCenteredString(font, text("welcome2"), left + w / 2, top + 57, Style.DIM);
        }
        if (busy) {
            int cy = top + h - 70;
            Style.round(g, left + 6, cy, w - 12, 21, Style.RAISED);
            g.drawString(font, font.plainSubstrByWidth(status, w - 24), left + 12, cy + 4, Style.TEXT, false);
            Style.bar(g, left + 12, cy + 15, w - 24, BuildOverlay.progress());
        }
        int iy = top + h - 44;
        Style.round(g, left + 6, iy, w - 51, 18, input.isFocused() ? Style.TEAL : 0xFF2A2F3D);
        Style.round(g, left + 7, iy + 1, w - 53, 16, 0xFF10121A);
    }
}
