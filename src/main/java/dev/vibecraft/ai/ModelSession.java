package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.function.BooleanSupplier;

/** One conversation in the format of one service. Keeps the history exactly as the service sent it, which reasoning models need. */
interface ModelSession {
    /** @param problem why the arguments could not be read, or null */
    record Call(String id, String name, JsonObject args, String problem) {}
    record Reply(String text, List<Call> calls, boolean cutOff) {}

    interface Factory {
        /** @param tools {name, description, input_schema}; empty for none. @param answer JSON schema every reply has to follow, or null */
        ModelSession open(AiBackend.Request request, JsonArray tools, JsonObject answer) throws AiException;
    }

    void user(String text);
    Reply next(BooleanSupplier cancelled) throws AiException, InterruptedException;
    /** Same order and number as the calls of the last reply. */
    void results(List<Call> calls, List<ToolRunner.Result> results);

    static Call call(String id, String name, String json) {
        try { return new Call(id, name, json == null || json.isBlank() ? new JsonObject() : com.google.gson.JsonParser.parseString(json).getAsJsonObject(), null); }
        catch (RuntimeException e) { return new Call(id, name, new JsonObject(), "The arguments were not valid JSON. Send the call again."); }
    }
}
