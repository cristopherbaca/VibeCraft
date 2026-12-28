package dev.vibecreator.integration;

import com.google.gson.JsonObject;
import dev.vibecreator.tool.ToolRegistry;
import dev.vibecreator.world.BuildHistory;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/** Extra knowledge and tools for one mod. Only loaded when every mod in {@link #requires()} is installed. */
public interface ModIntegration {
    Set<String> requires();

    default void registerTools(ToolRegistry tools) {}

    /** Adds facts the registries do not show, e.g. stress impact or thrust. */
    default void describe(BlockState state, JsonObject out, Set<String> roles) {}

    /** Called on the server thread before blocks are restored. */
    default void beforeUndo(BuildHistory history) {}
}
