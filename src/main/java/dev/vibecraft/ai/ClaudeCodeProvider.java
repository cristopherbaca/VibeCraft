package dev.vibecraft.ai;

import java.util.List;
import java.util.function.Supplier;

/** The player's own Claude Code program. It signs in by itself; VibeCraft never sees that sign-in. */
final class ClaudeCodeProvider implements AiProvider {
    @Override public String id() { return "claude-code"; }
    @Override public String title() { return "Claude Code"; }
    @Override public String about() { return "Runs the Claude Code program already installed on this computer, with the sign-in you gave it. Use counts towards that account's limits."; }
    @Override public KeyUse keyUse() { return KeyUse.NONE; }
    @Override public boolean usesNetwork() { return false; }

    /** These names always mean the newest model of their kind. Any other model name can be typed in. */
    @Override public List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException {
        ClaudeCodeBackend.version();
        return List.of(info("opus", "Opus (newest)"), info("sonnet", "Sonnet (newest)"), info("haiku", "Haiku (newest)"));
    }

    @Override public Capabilities inspect(Connection c, Supplier<String> key) { return info(c.model, c.model).capabilities(); }

    private static ModelInfo info(String id, String name) {
        Capabilities k = new Capabilities();
        k.tools = k.streaming = true;
        return new ModelInfo(id, name, k);
    }

    @Override public AiBackend backend(Connection c, Supplier<String> key) { return new ClaudeCodeBackend(); }
}
