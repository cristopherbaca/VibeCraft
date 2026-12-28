package dev.vibebuilding.tool;

/** A failure the AI should read and react to. The message is sent back as the tool result. */
public class ToolException extends RuntimeException {
    public ToolException(String message) { super(message); }
}
