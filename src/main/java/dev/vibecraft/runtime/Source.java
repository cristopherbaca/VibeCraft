package dev.vibecraft.runtime;

/** Who asked for an action. */
public enum Source {
    /** The AI in the game. */ AGENT,
    /** A program outside the game, over MCP. */ EXTERNAL,
    /** A script, in its body or after an event. */ SCRIPT,
    /** Scheduled or event-driven steps. */ AUTOMATION,
    /** The player's own equipment, which uses some of the same actions. Not AI. */ PLAYER;

    public boolean isAi() { return this != PLAYER; }
    /** Nobody is waiting for the answer, so no questions can be asked. */
    public boolean isUnattended() { return this == SCRIPT || this == AUTOMATION; }
}
