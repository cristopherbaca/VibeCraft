package dev.vibecraft.action;

import java.util.Arrays;
import java.util.List;

/** What an action needs. The owner sets each to allow, ask or deny in config.json; see docs/PERMISSIONS.md. */
public enum Permission {
    READ("look at the world, players and registries"),
    BUILD("change blocks"),
    COMMANDS("run game commands"),
    PLAYERS("change players: items, effects, attributes, position"),
    ENTITIES("spawn, change and remove creatures"),
    ENVIRONMENT("change time, weather, difficulty and game rules"),
    AUTOMATION("act later or when something happens"),
    MECHANICS("change game rules such as damage and drops"),
    SCRIPTS("write and run scripts"),
    CLIENT("use the camera and screenshots of the player's own game");

    public enum Mode { ALLOW, ASK, DENY }

    public final String meaning;

    Permission(String meaning) { this.meaning = meaning; }

    /** The name used in config.json, in scripts and towards the AI. */
    public String key() { return name().toLowerCase(java.util.Locale.ROOT); }

    /** @return null when there is no such permission */
    public static Permission byKey(String key) { return Arrays.stream(values()).filter(p -> p.key().equals(key)).findFirst().orElse(null); }

    public static List<String> keys() { return Arrays.stream(values()).map(Permission::key).toList(); }
}
