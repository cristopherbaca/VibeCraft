package dev.vibecraft.ui;

import dev.vibecraft.ai.ModelInfo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Picks a model from the list the provider itself just sent. */
final class ModelScreen extends VibeScreen {
    private static final int ROW = 20;
    private final List<ModelInfo> models;
    private final String selected;
    private final Consumer<ModelInfo> done;
    private String filter = "";
    private int scroll;

    ModelScreen(Screen parent, List<ModelInfo> models, String selected, Consumer<ModelInfo> done) {
        super(parent, "model.title");
        this.models = models;
        this.selected = selected;
        this.done = done;
    }

    @Override
    protected void build(int x, int y, int width) {
        EditBox f = field(x, y, width, "model.filter", filter, 60);
        f.setHint(text("model.filter").copy().withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        f.setResponder(s -> { filter = s; scroll = 0; });
        setInitialFocus(f);
    }

    private List<ModelInfo> shown() {
        String q = filter.toLowerCase(Locale.ROOT).strip();
        return models.stream().filter(m -> (m.id() + " " + m.name()).toLowerCase(Locale.ROOT).contains(q)).toList();
    }

    private int rows() { return (h - 60) / ROW; }
    private int listTop() { return top + 54; }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.clamp(scroll - (int) Math.signum(dy) * 2, 0, Math.max(0, shown().size() - rows()));
        return true;
    }

    private int rowAt(double mx, double my) {
        if (mx < left + 10 || mx > left + w - 10 || my < listTop()) return -1;
        int r = (int) (my - listTop()) / ROW;
        return r < rows() ? r + scroll : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int r = rowAt(mx, my);
        if (r >= 0 && r < shown().size()) { pick(shown().get(r)); return true; }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && !shown().isEmpty()) { pick(shown().getFirst()); return true; }
        return super.keyPressed(key, scan, mods);
    }

    private void pick(ModelInfo m) { done.accept(m); onClose(); }

    @Override
    protected void paint(GuiGraphics g, int mx, int my) {
        List<ModelInfo> list = shown();
        int hover = rowAt(mx, my);
        for (int i = scroll; i < Math.min(list.size(), scroll + rows()); i++) {
            ModelInfo m = list.get(i);
            int y = listTop() + (i - scroll) * ROW;
            boolean on = m.id().equals(selected);
            Style.round(g, left + 10, y, w - 20, ROW - 2, i == hover ? Style.mix(Style.RAISED, Style.BLUE, 0.25f) : on ? Style.MINE : Style.RAISED);
            String facts = m.capabilities().contextTokens == null && m.capabilities().tools == null ? "" : m.capabilities().describe().replace("tools: claimed, not tested", "✦").replace("tools: not tested, ", "");
            facts = facts.equals("tools: not tested") ? "" : facts;
            int fw = font.width(facts);
            g.drawString(font, fit(m.name().equals(m.id()) ? m.id() : m.name(), w - 40 - fw), left + 16, y + 5, on ? Style.BLUE : Style.TEXT, false);
            g.drawString(font, facts, left + w - 16 - fw, y + 5, Style.DIM, false);
        }
        if (list.isEmpty()) g.drawCenteredString(font, text("model.none"), left + w / 2, listTop() + 20, Style.DIM);
    }
}
