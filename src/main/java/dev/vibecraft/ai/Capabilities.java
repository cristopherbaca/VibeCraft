package dev.vibecraft.ai;

/** What a model can do. Null means nobody has told us; only a successful test sets {@link #toolsVerified}. */
public final class Capabilities {
    public Boolean tools, structuredOutput, streaming, vision;
    /** Anthropic only: whether the model takes adaptive thinking and an effort level. */
    public Boolean effort;
    public Integer contextTokens, maxOutputTokens;
    /** True after the model really called a tool in our test. */
    public boolean toolsVerified;

    /** Describes tools in text for models that are known not to support them. */
    public boolean needsTextTools() { return Boolean.FALSE.equals(tools); }

    public String describe() {
        StringBuilder sb = new StringBuilder(toolsVerified ? needsTextTools() ? "tools: through text, tested" : "tools: tested" : tools == null ? "tools: not tested" : tools ? "tools: claimed, not tested" : "tools: no");
        if (contextTokens != null) sb.append(", context: ").append(contextTokens >= 1000 ? contextTokens / 1000 + "k" : contextTokens);
        if (Boolean.TRUE.equals(vision)) sb.append(", vision");
        return sb.toString();
    }
}
