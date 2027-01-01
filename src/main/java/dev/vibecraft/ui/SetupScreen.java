package dev.vibecraft.ui;

import dev.vibecraft.ai.AiException;
import dev.vibecraft.ai.AiProvider;
import dev.vibecraft.ai.ClaudeCodeBackend;
import dev.vibecraft.ai.Connection;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.ai.ModelInfo;
import dev.vibecraft.ai.Providers;
import dev.vibecraft.auth.CredentialStore;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * VibeCraft Setup: choose a provider, sign in, choose a model, test it, save. Runs in the player's own game, so a key
 * goes straight from the field to the system's key store.
 */
public final class SetupScreen extends VibeScreen {
    private enum Step { PROVIDER, ACCESS, TEST }

    /** Also tells these buttons from the others. */
    private static final int PROVIDER_HEIGHT = 23;

    private final Connections all = VibeCraft.connections();
    private final Set<String> found = ConcurrentHashMap.newKeySet();
    private Step step = Step.PROVIDER;
    private Connection c;
    private boolean existing;
    private String key = "";
    private volatile Connections.Test result;
    private boolean searched;

    public SetupScreen() { this(null, null); }

    /** @param edit a saved connection to change, or null to add one */
    SetupScreen(Screen parent, Connection edit) {
        super(parent, "setup.title");
        if (edit == null) return;
        c = edit.copy();
        existing = true;
        step = Step.ACCESS;
    }

    @Override
    protected void build(int x, int y, int width) {
        switch (step) {
            case PROVIDER -> providers(x, y, width);
            case ACCESS -> access(x, y, width);
            case TEST -> test(x, y, width);
        }
    }

    private void providers(int x, int y, int width) {
        List<AiProvider> list = Providers.all().stream().filter(p -> !p.id().equals("claude-code") || ClaudeCodeBackend.isInstalled()).toList();
        int bw = (width - 6) / 2;
        for (int i = 0; i < list.size(); i++) {
            AiProvider p = list.get(i);
            addRenderableWidget(new Style.Button(x + i % 2 * (bw + 6), y + 32 + i / 2 * 27, bw, PROVIDER_HEIGHT, Style.QUIET, () -> Component.literal(p.title()), () -> choose(p)));
        }
        if (searched) return;
        searched = true;
        Thread.ofPlatform().daemon().name("VibeCraft local AI search").start(() -> {
            try { for (Connection local : Connections.findLocal()) found.add(local.provider); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); } // the search only helps to choose
        });
    }

    private void choose(AiProvider p) {
        c = new Connection();
        c.id = all.newId(p.id());
        c.provider = p.id();
        c.name = c.id.matches(".*-\\d+") ? p.title() + c.id.replaceAll(".*-(\\d+)$", " $1") : p.title();
        if (p.runsLocally()) c.timeoutSeconds = 600; // loading a big model takes minutes
        key = "";
        go(Step.ACCESS);
    }

    private void go(Step s) {
        step = s;
        message = Component.empty();
        refresh();
    }

    private AiProvider provider() { return Providers.all().stream().filter(p -> p.id().equals(c.provider)).findFirst().orElseThrow(); }

    private void access(int x, int y, int width) {
        AiProvider p = provider();
        int at = y + 56;
        EditBox name = field(x + 70, at, width - 70, "setup.name", c.name, 40);
        name.setResponder(s -> c.name = s);
        at += 22;
        if (p.keyUse() != AiProvider.KeyUse.NONE) {
            EditBox k = field(x + 70, at, width - 70, "setup.key", key, 1000);
            k.setFormatter((s, i) -> FormattedCharSequence.forward("•".repeat(s.length()), net.minecraft.network.chat.Style.EMPTY));
            if (existing && CredentialStore.saved(c.id) != null) k.setHint(text("setup.key_kept").copy().withStyle(ChatFormatting.DARK_GRAY));
            k.setResponder(s -> key = s);
            at += 22;
        }
        if (p.runsLocally() || p.id().equals("custom")) {
            EditBox url = field(x + 70, at, width - 70, "setup.address", c.baseUrl, 300);
            url.setHint(Component.literal(p.defaultUrl().isEmpty() ? "https://example.com/v1" : p.defaultUrl()).withStyle(ChatFormatting.DARK_GRAY));
            url.setResponder(s -> c.baseUrl = s);
            at += 22;
        }
        EditBox model = field(x + 70, at, width - 70 - 84, "setup.model", c.model, 200);
        model.setResponder(s -> c.model = s.strip());
        button(x + width - 80, at, 80, Style.QUIET, () -> text("setup.choose_model"), this::chooseModel);
        at += 26;
        int bw = (width - 6) / 2;
        button(x, at, bw, Style.QUIET, () -> text("back"), () -> { if (existing) onClose(); else go(Step.PROVIDER); });
        button(x + bw + 6, at, bw, Style.BLUE, () -> text("setup.test"), this::runTest);
    }

    /** The key in the field while it is new, otherwise the saved one. */
    private Supplier<String> currentKey() {
        String typed = key.strip();
        return typed.isEmpty() ? Connections.key(c) : () -> typed;
    }

    private void chooseModel() {
        var k = currentKey();
        Connection copy = c.copy();
        work(() -> {
            List<ModelInfo> models = copy.provider().models(copy, k);
            minecraft.execute(() -> { if (minecraft.screen == this) minecraft.setScreen(new ModelScreen(this, models, copy.model, m -> { c.model = m.id(); c.capabilities = m.capabilities(); })); });
            return models.isEmpty() ? text("setup.no_models") : Component.empty();
        });
    }

    private void runTest() {
        if (c.model.isBlank()) { chooseModel(); return; }
        var k = currentKey();
        Connection copy = c.copy();
        result = null;
        go(Step.TEST);
        work(() -> { result = Connections.test(copy, k); return Component.empty(); });
    }

    private void test(int x, int y, int width) {
        int bw = (width - 6) / 2, at = y + 140;
        button(x, at, bw, Style.QUIET, () -> text("back"), () -> { if (!busy) go(Step.ACCESS); });
        Connections.Test r = result;
        if (r == null) return;
        button(x + bw + 6, at, bw, Style.BLUE, () -> text(r.ok() ? all.isEmpty() || existing ? "setup.save" : "setup.save_use" : "setup.again"), () -> { if (r.ok()) save(true); else runTest(); });
        if (!existing && !all.isEmpty() || !r.ok()) button(x + bw + 6, at + 21, bw, Style.QUIET, () -> text("setup.save_only"), () -> save(false));
    }

    private void save(boolean use) {
        Connections.Test r = result;
        c.capabilities = r.capabilities();
        try {
            all.save(c, key);
            if (use && !existing) all.use(c.id);
            all.mark(c.id, r.ok() ? Connections.State.READY : Connections.State.FAILED, r.message());
        } catch (AiException | IOException e) {
            message = Component.literal(String.valueOf(e.getMessage()));
            return;
        }
        key = "";
        if (parent == null && minecraft.level != null) minecraft.setScreen(new ClaudeChatScreen());
        else minecraft.setScreen(parent instanceof ConnectionsScreen ? parent : new ConnectionsScreen(parent));
    }

    @Override
    protected void paint(GuiGraphics g, int mx, int my) {
        int x = left + 10, y = top + 30, width = w - 20;
        switch (step) {
            case PROVIDER -> {
                Style.center(g, text("setup.subtitle"), left + w / 2, y + 2, Style.TEXT);
                Style.center(g, text("setup.choose"), left + w / 2, y + 16, Style.DIM);
            }
            case ACCESS -> {
                Style.icon(g, c.provider, x + 2, y + 2, Style.BLUE);
                wrap(g, Component.translatableWithFallback("gui.vibecraft.about." + c.provider, provider().about()), x + 18, y, width - 18, Style.DIM);
            }
            case TEST -> {
                Connections.Test r = result;
                Style.icon(g, c.provider, x + 2, y + 2, Style.BLUE);
                g.drawString(font, fit(c.title(), width - 20), x + 18, y + 3, Style.TEXT, false);
                int at = y + 22;
                if (r == null) { wrap(g, text("setup.testing"), x, at, width, Style.DIM); return; }
                at = wrap(g, Component.literal(r.message()), x, at, width, r.ok() ? Style.GREEN : Style.RED) + 4;
                if (r.ok()) at = wrap(g, Component.literal(r.capabilities().describe()), x, at, width, Style.TEXT) + 4;
                if (r.ok() && !key.isBlank()) wrap(g, Component.literal(CredentialStore.place()), x, at, width, Style.DIM);
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        if (step == Step.PROVIDER) renderProviders(g);
        else if (step == Step.ACCESS) for (var child : children()) if (child instanceof EditBox b) g.drawString(font, fit(b.getMessage().getString(), 64), left + 10, b.getY(), Style.DIM, false);
    }

    /** Icons on the buttons, a dot on what runs on this computer, and a few words about the one under the mouse. */
    private void renderProviders(GuiGraphics g) {
        AiProvider hover = null;
        for (var child : children()) if (child instanceof Style.Button b && b.getHeight() == PROVIDER_HEIGHT) {
            AiProvider p = Providers.all().stream().filter(q -> q.title().equals(b.getMessage().getString())).findFirst().orElse(null);
            if (p == null) continue;
            Style.icon(g, p.id(), b.getX() + 8, b.getY() + 7, b.isHoveredOrFocused() ? Style.TEXT : Style.DIM);
            if (found.contains(p.id())) Style.dot(g, b.getRight() - 9, b.getY() + b.getHeight() / 2 - 1, Style.GREEN);
            if (b.isHoveredOrFocused()) hover = p;
        }
        Component info = hover != null ? Component.translatableWithFallback("gui.vibecraft.about." + hover.id(), hover.about()) : text(found.isEmpty() ? "setup.hover" : "setup.found");
        wrap(g, info, left + 10, top + 174, w - 20, Style.DIM);
    }
}
