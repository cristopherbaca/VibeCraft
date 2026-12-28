package dev.vibecraft.ai;

import java.util.List;
import java.util.function.Supplier;

/** A kind of AI service. Knows how to list its models and how to talk to one; nothing about Minecraft. */
public interface AiProvider {
    enum KeyUse { REQUIRED, OPTIONAL, NONE }

    String id();
    String title();
    /** One or two sentences for the setup screen: what it is, and who pays. */
    String about();
    default String defaultUrl() { return ""; }
    default KeyUse keyUse() { return KeyUse.REQUIRED; }
    /** The usual environment variable for the key, or empty. */
    default String keyVariable() { return ""; }
    /** False for a program on this computer that makes its own connection. */
    default boolean usesNetwork() { return true; }
    default boolean runsLocally() { return false; }

    /** Never empty on success; throws when the service cannot be reached. */
    List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException, InterruptedException;

    /** Facts about the chosen model, as far as the service tells. */
    default Capabilities inspect(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        for (ModelInfo m : models(c, key)) if (m.id().equals(c.model)) return m.capabilities();
        return new Capabilities();
    }

    AiBackend backend(Connection c, Supplier<String> key) throws AiException;
}
