package dev.vibecraft.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static dev.vibecraft.ai.Wire.*;

/** LM Studio on this computer: its own model list, which knows abilities, and its OpenAI-compatible chat. */
final class LmStudioProvider extends ChatCompletionsProvider {
    @Override public String id() { return "lmstudio"; }
    @Override public String title() { return "LM Studio"; }
    @Override public String about() { return "Models that run on this computer. Free and private. Start the server in LM Studio's Developer tab, and load a model with at least 16k context."; }
    @Override public String defaultUrl() { return "http://127.0.0.1:1234"; }
    @Override public boolean runsLocally() { return true; }
    @Override String chatPath() { return "/v1/chat/completions"; }

    @Override public List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        Http http = http(c, key);
        List<ModelInfo> out = new ArrayList<>();
        JsonObject native1;
        try { native1 = http.get("/api/v1/models"); }
        catch (AiException e) { // versions from before that list
            if (e.kind != AiException.Kind.UNAVAILABLE || e.getMessage().startsWith("Could not reach")) throw e;
            for (JsonElement m : list(http.get("/v1/models"), "data")) out.add(new ModelInfo(str(m.getAsJsonObject(), "id"), str(m.getAsJsonObject(), "id"), new Capabilities()));
            return out;
        }
        for (JsonElement e : list(native1, "models")) {
            JsonObject m = e.getAsJsonObject();
            if (!str(m, "type").equals("llm")) continue;
            Capabilities k = new Capabilities();
            k.tools = bool(child(m, "capabilities"), "trained_for_tool_use");
            k.vision = bool(child(m, "capabilities"), "vision");
            k.contextTokens = num(m, "max_context_length");
            boolean loaded = false;
            for (JsonElement i : list(m, "loaded_instances")) {
                loaded = true;
                Integer real = num(child(i.getAsJsonObject(), "config"), "context_length"); // what it was loaded with counts, not what it could do
                if (real != null) k.contextTokens = real;
            }
            out.add(new ModelInfo(str(m, "key"), str(m, "display_name") + (loaded ? " (loaded)" : ""), k));
        }
        return out;
    }
}
