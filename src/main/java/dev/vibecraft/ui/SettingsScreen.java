package dev.vibecraft.ui;

import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.AiException;
import dev.vibecraft.ai.Connection;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.mcp.ExternalMcp;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** How requests are shared between connections, how hard the AI thinks, and access for outside programs. */
public final class SettingsScreen extends VibeScreen {
    private static final List<String> EFFORTS = List.of("low", "medium", "high", "xhigh", "max"), KINDS = List.of("chat", "build", "engineering", "private");
    private final Connections all = VibeCraft.connections();
    private final List<Row> rows = new ArrayList<>();

    private record Row(String key, int y) {}

    public SettingsScreen(Screen parent) { super(parent, "settings.title"); }

    @Override
    protected void build(int x, int y, int width) {
        rows.clear();
        int at = y - 2;
        PilotService service = VibeCraft.service(); // null outside a world
        if (service != null) at = row(x, at, width, "settings.control", onOff(service.config.aiControl), () -> service.setAiControl(!service.config.aiControl));
        at = row(x, at, width, "settings.auto", onOff(all.autoRoute()), () -> all.change(d -> d.autoRoute = !d.autoRoute));
        for (String kind : KINDS) if (all.autoRoute() || kind.equals("private")) at = row(x, at, width, "settings.role." + kind, name(all.role(kind)), () -> {
            String next = next(all.role(kind), kind.equals("private"));
            all.change(d -> d.roles.put(kind, next));
        });
        at = row(x, at, width, "settings.fallback", onOff(!all.fallbacks().isEmpty()), () -> all.change(d -> {
            if (d.fallbacks.isEmpty()) d.connections.forEach(c -> d.fallbacks.add(c.id)); else d.fallbacks.clear();
        }));
        at = row(x, at, width, "settings.teamwork", all.teamwork() ? name(all.helper()) : onOff(false), () -> {
            String next = next(all.teamwork() ? all.helper() : "", false);
            all.change(d -> { d.helper = next; d.teamwork = !next.isEmpty(); });
        });
        at = row(x, at, width, "settings.mcp", text("settings.mcp." + all.externalMcp()), this::nextMcp);
        if (!ExternalMcp.url().isEmpty()) {
            button(x, at, width, Style.QUIET, () -> text("settings.mcp.copy", ExternalMcp.url()), () -> {
                minecraft.keyboardHandler.setClipboard(ExternalMcp.clientConfig());
                message = text("settings.mcp.copied");
            });
            at += 22;
        }
        if (service != null) row(x, at, width, "settings.effort", Component.literal(service.config.effort), () -> {
            service.config.effort = EFFORTS.get((EFFORTS.indexOf(service.config.effort) + 1) % EFFORTS.size());
            service.config.save();
        });
    }

    /** Off, looking only, building, and off again. */
    private void nextMcp() throws IOException, AiException {
        all.change(d -> d.externalMcp = switch (all.externalMcp()) { case "off" -> "read"; case "read" -> "build"; default -> "off"; });
        ExternalMcp.apply(minecraft.getSingleplayerServer(), VibeCraft.service(), all);
        String problem = ExternalMcp.problem();
        message = problem.isEmpty() ? text("settings.mcp." + all.externalMcp() + ".help") : Component.literal(problem);
    }

    private static Component onOff(boolean on) { return text(on ? "on" : "off"); }
    private Component name(String id) {
        Connection c = all.find(id);
        return c == null ? text("settings.active") : Component.literal(c.title());
    }

    /** The next connection in the list, with "none" at the end. */
    private String next(String id, boolean local) {
        List<String> ids = new ArrayList<>(all.all().stream().filter(c -> !local || c.local()).map(c -> c.id).toList());
        ids.add("");
        return ids.get((ids.indexOf(id) + 1) % ids.size());
    }

    private interface Change { void run() throws IOException, AiException; }

    private int row(int x, int y, int width, String key, Component value, Change change) {
        rows.add(new Row(key, y));
        int bw = width / 2 - 10;
        addRenderableWidget(new Style.Button(x + width - bw, y, bw, 16, Style.QUIET, () -> value, () -> {
            message = Component.empty(); // before the change, which may have something to say
            try { change.run(); } catch (IOException | AiException e) { message = Component.literal(String.valueOf(e.getMessage())); }
            refresh();
        }));
        return y + 20;
    }

    @Override
    protected void paint(GuiGraphics g, int mx, int my) {
        for (Row r : rows) {
            g.drawString(font, fit(text(r.key).getString(), w / 2), left + 10, r.y + 4, Style.TEXT, false);
            if (mx >= left + 10 && mx < left + w / 2 && my >= r.y && my < r.y + 18) setTooltipForNextRenderPass(font.split(text(r.key + ".info"), 220));
        }
    }
}
