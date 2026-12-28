package dev.vibecraft.ai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All kinds of AI service VibeCraft can talk to. */
public final class Providers {
    private static final Map<String, AiProvider> ALL = new LinkedHashMap<>();
    static {
        for (AiProvider p : List.of(new AnthropicProvider(), new OpenAiProvider(), new GeminiProvider(), new OllamaProvider(), new LmStudioProvider(), new ChatCompletionsProvider(), new ClaudeCodeProvider())) ALL.put(p.id(), p);
    }

    private Providers() {}

    public static List<AiProvider> all() { return List.copyOf(ALL.values()); }

    public static AiProvider require(String id) throws AiException {
        AiProvider p = ALL.get(id);
        if (p == null) throw new AiException(AiException.Kind.BAD_REQUEST, "Unknown AI provider \"" + id + "\". Known: " + String.join(", ", ALL.keySet()));
        return p;
    }
}
