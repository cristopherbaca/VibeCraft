package dev.vibecraft.tool;

/** A failure the AI should read and react to. The message and the code are sent back as the result of the action. */
public class ToolException extends RuntimeException {
    private final String code;

    public ToolException(String message) { this("failed", message); }

    /** @param code short and stable, for programs; see {@link dev.vibecraft.runtime.ActionResult} */
    public ToolException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() { return code; }
}
