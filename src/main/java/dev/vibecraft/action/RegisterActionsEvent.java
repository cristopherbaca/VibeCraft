package dev.vibecraft.action;

import net.neoforged.bus.api.Event;

/** Fired on the game event bus when a world starts, so that other mods can add actions without VibeCraft knowing them. */
public final class RegisterActionsEvent extends Event {
    private final ActionRegistry registry;

    public RegisterActionsEvent(ActionRegistry registry) { this.registry = registry; }

    public ActionRegistry registry() { return registry; }
}
