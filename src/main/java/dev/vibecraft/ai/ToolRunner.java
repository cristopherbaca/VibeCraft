package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** What a backend needs from the game: the tool list, and a way to run one. */
public interface ToolRunner {
    record Result(String text, boolean error) {}

    /** Entries of {name, description, input_schema}. Must be identical for the whole task. */
    JsonArray definitions();

    /** Extra facts for MCP clients: title, readOnlyHint and the like. Null when there are none. */
    default JsonObject annotations(String name) { return null; }

    Result run(String name, JsonObject input);
}
