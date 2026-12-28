package dev.vibebuilding.ai;

/** The message is written for the player and never contains credentials. */
public class AiException extends Exception {
    public AiException(String message) { super(message); }
}
