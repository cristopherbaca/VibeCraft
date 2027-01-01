package dev.vibecraft.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** The conversation with the AI, docked at the side so the building stays in view. The game keeps running behind it. */
public final class ClaudeChatScreen extends Screen {
    private record Line(boolean mine, String text, long at) {}

    private static final int MAX_LINES = 200;
    private static final String[] IDEAS = {"castle", "village", "gear", "army", "surprise"}, SPEEDS = {"instant", "normal", "cinematic"};
    private static final List<Line> LINES = new ArrayList<>();
    /** What the current task did before the step it is at. */
    private static final ArrayDeque<String> STEPS = new ArrayDeque<>();
    private static String status = "", draft = "", model = "", modelState = "", modelDetail = "";
    private static int speed = 1;

    private final List<Style.Button> ideas = new ArrayList<>();
    private EditBox input;
    private Style.Button stop, undo, retry, change;
    private int left, top, w, h, scroll, contentHeight;
    /** The list of connections below the name of the model. */
    private boolean picking;
    private int pickerHeight;

    public ClaudeChatScreen() { super(Component.literal("VibeCraft")); }

    static String status() { return status; }

    static void receive(ChatPayload p) {
        Minecraft mc = Minecraft.getInstance();
        switch (p.kind()) {
            case ChatPayload.STATUS -> {
                // A new kind of step, not just another number: keep the last one in view.
                if (p.text().isEmpty()) STEPS.clear();
                else if (!status.isEmpty() && !kind(status).equals(kind(p.text()))) {
                    STEPS.remove(status);
                    STEPS.add(status);
                    if (STEPS.size() > 3) STEPS.removeFirst();
                }
                status = p.text();
            }
            case ChatPayload.OPEN -> {
                setSpeed(p.text());
                mc.setScreen(new ClaudeChatScreen());
            }
            case ChatPayload.SPEED -> setSpeed(p.text());
            case ChatPayload.MODEL -> {
                String[] parts = p.text().split("\n", 3);
                if (parts.length == 3) { modelState = parts[0]; model = parts[1]; modelDetail = parts[2]; }
            }
            case ChatPayload.SCREEN -> ClientHooks.openScreen(p.text());
            default -> {
                add(new Line(false, p.text(), System.currentTimeMillis()));
                if (!(mc.screen instanceof ClaudeChatScreen) && mc.player != null)
                    mc.player.displayClientMessage(Component.literal("[VibeCraft] ").withStyle(ChatFormatting.AQUA).append(Component.literal(p.text()).withStyle(ChatFormatting.WHITE)), false);
            }
        }
    }

    private static String kind(String status) { return status.replaceAll("[0-9.,%]+", ""); }

    private static void setSpeed(String name) { for (int i = 0; i < SPEEDS.length; i++) if (SPEEDS[i].equals(name)) speed = i; }

    /** Conversations belong to one world. */
    static void reset() { LINES.clear(); STEPS.clear(); status = draft = model = modelState = modelDetail = ""; }

    private static void add(Line l) {
        LINES.add(l);
        if (LINES.size() > MAX_LINES) LINES.removeFirst();
        if (Minecraft.getInstance().screen instanceof ClaudeChatScreen s) s.scroll = 0;
    }

    private static Component text(String key) { return Component.translatable("gui.vibecraft." + key); }

    @Override
    protected void init() {
        w = Math.clamp((int) (width * 0.4), Math.min(180, width - 12), 280);
        h = height;
        left = width - w;
        top = 0;
        picker();
        int y = top + h - 44, bw = (w - 12 - 9) / 4;
        input = addRenderableWidget(new EditBox(font, left + 12, y + 6, w - 60, 12, text("message")));
        input.setBordered(false);
        input.setMaxLength(8000);
        input.setHint(text("hint").copy().withStyle(ChatFormatting.DARK_GRAY));
        input.setValue(draft);
        input.setResponder(s -> draft = s);
        setInitialFocus(input);
        addRenderableWidget(new Style.Button(left + w - 42, y, 36, 18, Style.BLUE, () -> text("send"), this::send));
        y += 23;
        stop = addRenderableWidget(new Style.Button(left + 6, y, bw, 15, Style.RED, () -> text("stop"), () -> command("cancel")));
        undo = addRenderableWidget(new Style.Button(left + 9 + bw, y, bw, 15, Style.QUIET, () -> text("undo"), () -> command("undo")));
        addRenderableWidget(new Style.Button(left + 12 + bw * 2, y, bw, 15, Style.QUIET, () -> text("speed_" + SPEEDS[speed]), () -> { command("speed " + SPEEDS[(speed + 1) % 3]); }));
        addRenderableWidget(new Style.Button(left + 15 + bw * 3, y, bw, 15, Style.QUIET, () -> Component.literal("⚙"), () -> command("settings")));
        retry = addRenderableWidget(new Style.Button(left + 12, top + 62, (w - 28) / 2, 15, Style.BLUE, () -> text("reconnect"), () -> command("reconnect")));
        change = addRenderableWidget(new Style.Button(left + 16 + (w - 28) / 2, top + 62, (w - 28) / 2, 15, Style.QUIET, () -> text("switch"), () -> command("connections")));
        retry.visible = change.visible = false;
        ideas.clear();
        for (int i = 0; i < IDEAS.length; i++) {
            Component idea = text("idea_" + IDEAS[i]);
            ideas.add(addRenderableWidget(new Style.Button(left + 14, top + 78 + i * 20, w - 28, 17, Style.QUIET, () -> idea, () -> { input.setValue(idea.getString()); send(); })));
        }
    }

    /** The active model, and on a click the saved connections to switch to. */
    private void picker() {
        int bw = Math.min(w - 86, 150), x = left + w - 8 - bw;
        addRenderableWidget(new Style.Button(x, top + 5, bw, 15, Style.QUIET, () -> Component.literal(model.isEmpty() ? text("models").getString() : shortModel(bw - 22)), () -> {
            if (!minecraft.hasSingleplayerServer()) { command("connections"); return; }
            picking = !picking;
            rebuildWidgets();
        }));
        pickerHeight = 0;
        if (!picking) return;
        var saved = dev.vibecraft.mod.VibeCraft.connections().all();
        int n = 0;
        for (var c : saved.subList(0, Math.min(8, saved.size()))) {
            addRenderableWidget(new Style.Button(left + 12, top + 29 + n++ * 17, w - 24, 16, Style.QUIET, () -> Component.literal(c.title()), () -> { picking = false; command("use " + c.id); rebuildWidgets(); }));
        }
        addRenderableWidget(new Style.Button(left + 12, top + 29 + n++ * 17, w - 24, 16, Style.BLUE, () -> text("manage"), () -> { picking = false; command("connections"); }));
        pickerHeight = n * 17 + 5;
    }

    /** The connection and its model; only the model where there is little room. */
    private String shortModel(int room) {
        int dot = model.lastIndexOf(" · ");
        return font.plainSubstrByWidth(font.width(model) > room && dot >= 0 ? model.substring(dot + 3) : model, room);
    }

    private void command(String c) { minecraft.player.connection.sendCommand("vibe " + c); }

    void send() {
        String text = input.getValue().strip();
        if (text.isEmpty()) return;
        add(new Line(true, text, System.currentTimeMillis()));
        input.setValue("");
        command("\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
    }

    /** For the client demo: a conversation in the middle of a task, without asking an AI. */
    static ClaudeChatScreen sample(boolean picking) {
        add(new Line(true, "Build a small stone bridge over the river", 0));
        add(new Line(false, "I found the river 14 blocks east of you. It is 9 blocks wide, so I will use a single arch with a 3 block path.", 0));
        add(new Line(true, "Use dark materials", 0));
        for (String s : List.of("Inspecting the terrain", "Planning", "Placing blocks 120/344")) receive(new ChatPayload(ChatPayload.STATUS, s));
        receive(new ChatPayload(ChatPayload.MODEL, "READY\nClaude Code · opus\n"));
        var screen = new ClaudeChatScreen();
        screen.picking = picking;
        return screen;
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

    private static boolean offline() { return status.isEmpty() && modelState.equals("FAILED"); }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void tick() {
        boolean busy = !status.isEmpty();
        stop.active = busy;
        undo.active = !busy;
        retry.visible = change.visible = offline();
        for (Style.Button b : ideas) b.visible = LINES.isEmpty() && !busy && !offline() && !picking && b.getBottom() < top + h - 50;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        long now = System.currentTimeMillis();
        boolean busy = !status.isEmpty();
        g.fill(left, top, left + w, top + h, Style.BASE & 0xF6FFFFFF);
        g.fill(left - 1, top, left, top + h, Style.LINE);
        Style.triad(g, left + 10, top + 11, busy);
        g.drawString(font, "VibeCraft", left + 26, top + 9, Style.TEXT, false);
        Style.divider(g, left, top + 24, w);

        if (offline()) {
            Style.box(g, left + 8, top + 30, w - 16, 52, Style.SURFACE, Style.mix(Style.LINE, Style.RED, 0.5f));
            var why = font.split(Component.literal(modelDetail), w - 32);
            for (int i = 0; i < Math.min(3, why.size()); i++) g.drawString(font, why.get(i), left + 14, top + 35 + i * 9, Style.TEXT, false);
        }
        int steps = STEPS.size() * 10;
        drawLines(g, top + (offline() ? 86 : 25), top + h - (busy ? 72 + steps : 50), now);

        if (LINES.isEmpty() && !busy && !offline() && !picking) {
            Style.center(g, text("welcome"), left + w / 2, top + 44, Style.TEXT);
            Style.center(g, text("welcome2"), left + w / 2, top + 57, Style.DIM);
        }
        if (busy) drawProgress(g, top + h - 68 - steps);
        int iy = top + h - 44;
        Style.box(g, left + 6, iy, w - 51, 18, Style.SURFACE, input.isFocused() ? Style.BLUE : Style.LINE);
        if (pickerHeight > 0) Style.box(g, left + 7, top + 25, w - 14, pickerHeight + 3, Style.SURFACE, Style.LINE_STRONG);
    }

    /** The conversation from the newest line upwards. Your messages sit in a box on the right; answers are plain text, like in a document. */
    private void drawLines(GuiGraphics g, int areaTop, int areaBottom, long now) {
        int y = areaBottom + scroll, total = 0;
        g.enableScissor(left, areaTop, left + w, areaBottom);
        for (Line l : LINES.reversed()) {
            List<FormattedCharSequence> rows = font.split(Component.literal(l.text), l.mine ? w - 56 : w - 24);
            int bh = rows.size() * 10 + (l.mine ? 8 : 2), bw = rows.stream().mapToInt(font::width).max().orElse(0) + 14;
            y -= bh + 8;
            total += bh + 8;
            if (y > areaBottom || y + bh < areaTop) continue;
            float in = Math.min(1, (now - l.at) / 150f);
            int x = l.mine ? left + w - 10 - bw : left + 12;
            if (l.mine) Style.box(g, x, y, bw, bh, Style.RAISED, Style.LINE);
            for (int r = 0; r < rows.size(); r++) g.drawString(font, rows.get(r), l.mine ? x + 7 : x, y + (l.mine ? 5 : 1) + r * 10, Style.mix(Style.BASE, Style.TEXT, in), false);
        }
        g.disableScissor();
        contentHeight = total;
    }

    /** What the AI did last and what it does now. */
    private void drawProgress(GuiGraphics g, int y) {
        Style.divider(g, left, y, w);
        Style.bar(g, left, y, w, BuildOverlay.progress());
        for (String step : STEPS) {
            Style.dot(g, left + 13, y + 8, Style.mix(Style.BASE, Style.GREEN, 0.7f));
            g.drawString(font, font.plainSubstrByWidth(step, w - 36), left + 22, y + 6, Style.FAINT, false);
            y += 10;
        }
        Style.dot(g, left + 13, y + 8, Style.CYAN);
        g.drawString(font, font.plainSubstrByWidth(status, w - 36), left + 22, y + 6, Style.TEXT, false);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int bw = Math.min(w - 86, 150);
        if (!model.isEmpty()) Style.dot(g, left + w - 8 - bw + 6, top + 11, switch (modelState) { case "READY" -> Style.GREEN; case "FAILED" -> Style.RED; case "CHECKING" -> Style.CYAN; default -> Style.FAINT; });
    }
}
