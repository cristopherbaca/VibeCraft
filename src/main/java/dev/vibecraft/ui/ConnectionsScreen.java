package dev.vibecraft.ui;

import dev.vibecraft.ai.Connection;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.ai.Providers;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** All saved AI connections with their state: switch, check, change, remove. */
public final class ConnectionsScreen extends VibeScreen {
    private static final int ROW = 34;
    private final Connections all = VibeCraft.connections();
    private int page;
    private String removing = "";
    private boolean checked;

    public ConnectionsScreen(Screen parent) { super(parent, "connections.title"); }

    private int perPage() { return Math.max(1, (h - 100) / ROW); }

    private List<Connection> shown() { return all.all().stream().skip((long) page * perPage()).limit(perPage()).toList(); }

    @Override
    protected void build(int x, int y, int width) {
        int pages = Math.max(1, (all.all().size() + perPage() - 1) / perPage());
        page = Math.min(page, pages - 1);
        int bw = 44, at = y;
        for (Connection c : shown()) {
            int bx = x + width - 4 * (bw + 3);
            boolean active = all.active() != null && all.active().id.equals(c.id);
            if (!active) small(bx, at + 14, bw, Style.BLUE, "connections.use", () -> act(() -> all.use(c.id)));
            small(bx + bw + 3, at + 14, bw, Style.QUIET, "connections.check", () -> check(List.of(c)));
            small(bx + 2 * (bw + 3), at + 14, bw, Style.QUIET, "connections.edit", () -> minecraft.setScreen(new SetupScreen(this, c)));
            small(bx + 3 * (bw + 3), at + 14, bw, Style.RED, removing.equals(c.id) ? "connections.sure" : "connections.remove", () -> {
                if (!removing.equals(c.id)) { removing = c.id; refresh(); return; }
                act(() -> all.remove(c.id));
            });
            at += ROW;
        }
        int by = top + h - 48, third = (width - 12) / 4;
        button(x, by, third, all.isEmpty() ? Style.BLUE : Style.QUIET, () -> text("connections.add"), () -> minecraft.setScreen(new SetupScreen(this, null)));
        button(x + third + 4, by, third, Style.QUIET, () -> text("connections.check_all"), () -> check(all.all()));
        button(x + 2 * (third + 4), by, third, Style.QUIET, () -> text("settings"), () -> minecraft.setScreen(new SettingsScreen(this)));
        if (pages > 1) button(x + 3 * (third + 4), by, third, Style.QUIET, () -> Component.literal((page + 1) + " / " + pages), () -> { page = (page + 1) % pages; refresh(); });
        else if (minecraft.level != null) button(x + 3 * (third + 4), by, third, Style.BLUE, () -> text("chat"), () -> minecraft.setScreen(new ClaudeChatScreen()));
        if (!checked) {
            checked = true;
            check(all.all().stream().filter(c -> all.status(c.id).state() == Connections.State.UNKNOWN).toList());
        }
    }

    private void small(int x, int y, int width, int accent, String key, Runnable action) { addRenderableWidget(new Style.Button(x, y, width, 14, accent, () -> text(key), action)); }

    private interface Act { void run() throws Exception; }
    private void act(Act a) {
        removing = "";
        try { a.run(); message = Component.empty(); } catch (Exception e) { message = Component.literal(String.valueOf(e.getMessage())); }
        refresh();
    }

    /** Free: only asks each service for its model list. */
    private void check(List<Connection> list) {
        if (list.isEmpty()) return;
        work(() -> {
            List<Thread> threads = list.stream().map(c -> Thread.ofVirtual().start(() -> {
                try { all.check(c); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } // not expected: they finish even when the screen is closed
            })).toList();
            for (Thread t : threads) t.join();
            return Component.empty();
        });
    }

    @Override
    protected void paint(GuiGraphics g, int mx, int my) {
        int x = left + 10, y = top + 30, width = w - 20;
        List<Connection> list = shown();
        if (list.isEmpty()) Style.center(g, text("connections.none"), left + w / 2, y + 20, Style.DIM);
        for (Connection c : list) {
            boolean active = all.active() != null && all.active().id.equals(c.id);
            Connections.Status s = all.status(c.id);
            Style.box(g, x - 4, y - 3, width + 8, ROW - 3, active ? Style.SELECTED : Style.SURFACE, Style.LINE);
            if (active) g.fill(x - 4, y - 2, x - 3, y + ROW - 7, Style.BLUE);
            Style.icon(g, c.provider, x, y + 1, active ? Style.TEXT : Style.DIM);
            Style.dot(g, x + 15, y + 4, switch (s.state()) { case READY -> Style.GREEN; case FAILED -> Style.RED; case CHECKING -> Style.CYAN; case UNKNOWN -> Style.FAINT; });
            String place = text(Providers.all().stream().anyMatch(q -> q.id().equals(c.provider) && q.runsLocally()) ? "connections.local" : "connections.cloud").getString();
            String tag = active ? text("connections.active").getString() + " · " + place : place;
            g.drawString(font, fit(c.title(), width - 40 - font.width(tag)), x + 24, y + 1, Style.TEXT, false);
            g.drawString(font, tag, x + width - font.width(tag), y + 1, active ? Style.BLUE : Style.DIM, false);
            g.drawString(font, fit(s.text(), width - 4 * 47 - 6), x, y + 17, Style.DIM, false);
            if (mx >= x && mx < x + width - 190 && my >= y + 14 && my < y + 28) setTooltipForNextRenderPass(font.split(Component.literal(s.text() + "\n" + c.capabilities.describe()), 220));
            y += ROW;
        }
    }
}
