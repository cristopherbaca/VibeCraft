package dev.vibebuilding.tool;

import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** The complete list of things the AI can do. Anything not registered here is impossible for it. */
public final class ToolRegistry {
    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public void add(String name, String description, Schema schema, Tool.Handler handler) {
        if (tools.putIfAbsent(name, new Tool(name, description, schema.build(), handler)) != null)
            throw new IllegalStateException("Duplicate tool " + name);
    }

    public Collection<Tool> all() { return tools.values(); }

    public Tool require(String name, JsonObject args) {
        Tool tool = tools.get(name);
        if (tool == null) throw new ToolException("Unknown tool " + name);
        Schema.validate(tool.schema(), args, "");
        return tool;
    }
}
