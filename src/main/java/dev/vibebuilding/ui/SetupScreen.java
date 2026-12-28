package dev.vibebuilding.ui;

import dev.vibebuilding.ai.AiException;
import dev.vibebuilding.ai.ClaudeCodeBackend;
import dev.vibebuilding.agent.PilotService;
import dev.vibebuilding.auth.CredentialStore;
import dev.vibebuilding.mod.VibeBuilding;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.util.List;

/** Provider, model and key. Runs in the player's own game, so the key goes straight from this field to the Keychain. */
public final class SetupScreen extends Screen {
    private static final List<String> MODELS = List.of("claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5", "claude-fable-5-2");
    private final PilotService service = VibeBuilding.service();
    private String provider = service.config.provider.isEmpty() ? "api" : service.config.provider;
    private String model = service.config.model;
    private EditBox key;
    private volatile String message = "";

    public SetupScreen() { super(Component.literal("VibeBuilding setup")); }

    @Override
    protected void init() {
        int x = width / 2 - 130, y = height / 2 - 70;
        List<String> providers = ClaudeCodeBackend.isInstalled() ? List.of("api", "claude-code") : List.of("api");
        addRenderableWidget(CycleButton.<String>builder(p -> Component.literal(p.equals("api") ? "Anthropic API key" : "Claude Code on this Mac")).withValues(providers)
                .withInitialValue(providers.contains(provider) ? provider : "api").create(x, y, 260, 20, Component.literal("Connect with"), (b, v) -> { provider = v; key.setEditable(v.equals("api")); }));
        addRenderableWidget(CycleButton.<String>builder(Component::literal).withValues(MODELS).withInitialValue(MODELS.contains(model) ? model : MODELS.getFirst())
                .create(x, y + 24, 260, 20, Component.literal("Model"), (b, v) -> model = v));
        key = addRenderableWidget(new EditBox(font, x, y + 62, 260, 20, Component.literal("API key")));
        key.setMaxLength(300);
        key.setFormatter((s, i) -> FormattedCharSequence.forward("*".repeat(s.length()), net.minecraft.network.chat.Style.EMPTY));
        key.setEditable(provider.equals("api"));
        addRenderableWidget(Button.builder(Component.literal("Save and test"), b -> save()).bounds(x, y + 88, 128, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Remove saved key"), b -> work(() -> { CredentialStore.delete(); return "The saved key was removed."; })).bounds(x + 132, y + 88, 128, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(x, y + 112, 260, 20).build());
    }

    private void save() {
        String entered = key.getValue().strip();
        key.setValue("");
        work(() -> {
            if (provider.equals("api") && !entered.isEmpty()) CredentialStore.save(entered);
            service.config.provider = provider;
            service.config.model = model;
            service.config.save();
            return "Connected: " + service.backend().test(model) + ". You can close this and build.";
        });
    }

    private interface Work { String run() throws IOException, AiException, InterruptedException; }

    private void work(Work w) {
        message = "Working...";
        Thread.ofPlatform().daemon().name("VibeBuilding setup").start(() -> {
            try { message = w.run(); }
            catch (IOException | AiException e) { message = e.getMessage(); }
            catch (InterruptedException e) { message = "Interrupted."; }
        });
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        Style.panel(g, width / 2 - 145, height / 2 - 108, 290, 216);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        int y = height / 2 - 70;
        g.drawCenteredString(font, title, width / 2, y - 24, 0xFFFFFF);
        g.drawString(font, provider.equals("api") ? "API key (from platform.claude.com, billed separately from Claude Pro):" : "Uses your own Claude Code sign-in and plan limits.", width / 2 - 130, y + 50, 0xA0A0A0);
        g.drawWordWrap(font, Component.literal(message), width / 2 - 130, y + 138, 260, 0xFFD080);
    }
}
