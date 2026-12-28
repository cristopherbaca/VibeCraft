package dev.createpilot.tool;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.createpilot.agent.AgentTask;

/** One operation the AI may perform. Handlers run on the agent thread and hop to the server thread themselves. */
public record Tool(String name, String description, JsonObject schema, Handler handler) {
    @FunctionalInterface
    public interface Handler { JsonElement call(AgentTask task, JsonObject args) throws Exception; }
}
