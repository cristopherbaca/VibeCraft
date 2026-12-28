package dev.createpilot.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The conversation with Claude. The game keeps running behind it, so building goes on while it is open. */
public final class ClaudeChatScreen extends Screen {
    private record Line(boolean mine, String text) {}

    private static final int ORANGE = 0xFFD97757, CREAM = 0xFFF5F0E8, PANEL = 0xF0201D1A, MINE = 0xFF3A2C25, THEIRS = 0xFF2B2826, MAX_LINES = 200;
    private static final List<Line> LINES = new ArrayList<>();
    private static String status = "", draft = "";

    private EditBox input;
    private int left, top, w, h, scroll, contentHeight;

    public ClaudeChatScreen() { super(Component.literal("Claude")); }

    static void receive(ChatPayload p) {
        Minecraft mc = Minecraft.getInstance();
        switch (p.kind()) {
            case ChatPayload.STATUS -> status = p.text();
            case ChatPayload.OPEN -> mc.setScreen(new ClaudeChatScreen());
            default -> {
                add(new Line(false, p.text()));
                if (!(mc.screen instanceof ClaudeChatScreen) && mc.player != null)
                    mc.player.displayClientMessage(Component.literal("[Claude] ").withStyle(ChatFormatting.GOLD).append(Component.literal(p.text()).withStyle(ChatFormatting.WHITE)), false);
            }
        }
    }

    /** Conversations belong to one world. */
    static void reset() { LINES.clear(); status = ""; draft = ""; }

    private static void add(Line l) {
        LINES.add(l);
        if (LINES.size() > MAX_LINES) LINES.removeFirst();
        if (Minecraft.getInstance().screen instanceof ClaudeChatScreen s) s.scroll = 0;
    }

    @Override
    protected void init() {
        w = Math.min(width - 20, 380);
        h = Math.min(height - 20, 300);
        left = (width - w) / 2;
        top = (height - h) / 2;
        int y = top + h - 26;
        input = addRenderableWidget(new EditBox(font, left + 6, y, w - 62, 20, Component.literal("Message")));
        input.setMaxLength(8000);
        input.setHint(Component.literal("Ask or tell Claude what to build...").withStyle(ChatFormatting.DARK_GRAY));
        input.setValue(draft);
        input.setResponder(s -> draft = s);
        setInitialFocus(input);
        button("Send", left + w - 52, y, 46, 20, this::send);
        button("Stop", left + w - 124, top + 4, 36, 14, () -> command("cancel"));
        button("Undo", left + w - 86, top + 4, 36, 14, () -> command("undo"));
        button("Setup", left + w - 48, top + 4, 42, 14, () -> command("setup"));
    }

    private void button(String text, int x, int y, int bw, int bh, Runnable r) { addRenderableWidget(Button.builder(Component.literal(text), b -> { r.run(); setFocused(input); }).bounds(x, y, bw, bh).build()); }

    private void command(String c) { minecraft.player.connection.sendCommand("claude " + c); }

    void send() {
        String text = input.getValue().strip();
        if (text.isEmpty()) return;
        add(new Line(true, text));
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
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.clamp(scroll + (int) (dy * 20), 0, Math.max(0, contentHeight - (h - 66)));
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        g.fill(left - 1, top - 1, left + w + 1, top + h + 1, ORANGE);
        g.fill(left, top, left + w, top + h, PANEL);
        g.drawString(font, "✻ Claude", left + 8, top + 7, ORANGE, false);
        g.fill(left, top + 21, left + w, top + 22, 0x60D97757);

        int areaTop = top + 24, areaBottom = top + h - 42, y = areaBottom + scroll, total = 0;
        g.enableScissor(left, areaTop, left + w, areaBottom);
        for (int i = LINES.size() - 1; i >= 0; i--) {
            Line l = LINES.get(i);
            List<FormattedCharSequence> rows = font.split(Component.literal(l.text), w - 60);
            int bh = rows.size() * 10 + 8, bw = rows.stream().mapToInt(font::width).max().orElse(0) + 10;
            y -= bh + 4;
            total += bh + 4;
            int x = l.mine ? left + w - 8 - bw : left + 8;
            if (y > areaBottom || y + bh < areaTop) continue;
            g.fill(x, y, x + bw, y + bh, l.mine ? MINE : THEIRS);
            g.fill(l.mine ? x + bw - 1 : x, y, l.mine ? x + bw : x + 1, y + bh, l.mine ? CREAM : ORANGE);
            for (int r = 0; r < rows.size(); r++) g.drawString(font, rows.get(r), x + 5, y + 5 + r * 10, CREAM, false);
        }
        g.disableScissor();
        contentHeight = total;
        if (LINES.isEmpty()) g.drawCenteredString(font, "Hi! What should we build?", left + w / 2, top + h / 2 - 10, 0xFFA09890);
        if (!status.isEmpty()) g.drawString(font, "✻ " + status + ".".repeat((int) (System.currentTimeMillis() / 400 % 4)), left + 8, top + h - 37, ORANGE, false);
    }
}
