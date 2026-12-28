package dev.vibecraft.ai;

/** The message is written for the player and never contains credentials. */
public class AiException extends Exception {
    /** Whether another connection could do better: not for a request the AI itself declined. */
    public enum Kind { UNAVAILABLE, LIMIT, KEY, BAD_REQUEST, OTHER }

    public final Kind kind;

    public AiException(String message) { this(Kind.OTHER, message); }
    public AiException(Kind kind, String message) { super(message); this.kind = kind; }

    public boolean worthFallback() { return kind == Kind.UNAVAILABLE || kind == Kind.LIMIT || kind == Kind.KEY; }
}
