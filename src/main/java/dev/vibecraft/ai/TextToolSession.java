package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.List;
import java.util.function.BooleanSupplier;

/** Lets models without native tool calls use tools: they answer with one JSON object, which is checked like any other call. */
final class TextToolSession implements ModelSession {
    static final JsonObject ANSWER = JsonParser.parseString("""
            {"type":"object","properties":{"tool":{"type":"string"},"arguments":{"type":"object"},"answer":{"type":"string"}},"additionalProperties":false}""").getAsJsonObject();

    private final ModelSession inner;

    TextToolSession(ModelSession.Factory factory, AiBackend.Request r, JsonArray tools) throws AiException {
        StringBuilder sb = new StringBuilder(r.system()).append("""


                HOW TO USE TOOLS. Reply with exactly one JSON object and nothing else.
                To use a tool: {"tool":"name","arguments":{...}}
                When everything is done, or to just talk: {"answer":"your message to the player"}
                You then receive the tool's result and may use the next tool. Tools, with the JSON schema of their arguments:
                """);
        for (JsonElement e : tools) {
            JsonObject t = e.getAsJsonObject();
            sb.append("- ").append(t.get("name").getAsString()).append(": ").append(t.get("description").getAsString()).append(" Arguments: ").append(t.get("input_schema")).append('\n');
        }
        inner = factory.open(new AiBackend.Request(sb.toString(), r.prompt(), r.model(), r.effort(), r.maxTurns()), new JsonArray(), ANSWER);
    }

    @Override public void user(String text) { inner.user(text); }

    @Override public Reply next(BooleanSupplier cancelled) throws AiException, InterruptedException {
        Reply r = inner.next(cancelled);
        return r.cutOff() ? new Reply(r.text(), List.of(), true) : parse(r.text());
    }

    @Override public void results(List<Call> calls, List<ToolRunner.Result> results) {
        for (int i = 0; i < calls.size(); i++) inner.user((results.get(i).error() ? "Error from " : "Result of ") + calls.get(i).name() + ":\n" + results.get(i).text());
    }

    /** Accepts text or code fences around the object. Anything without a "tool" is the final answer. */
    static Reply parse(String text) {
        for (int at = text.indexOf('{'); at >= 0; at = text.indexOf('{', at + 1)) {
            JsonObject o = objectAt(text, at);
            if (o == null) continue;
            if (o.has("tool") && o.get("tool").isJsonPrimitive() && !o.get("tool").getAsString().isBlank()) {
                JsonElement args = o.get("arguments");
                boolean ok = args == null || args.isJsonObject();
                return new Reply("", List.of(new Call("", o.get("tool").getAsString(), args != null && ok ? args.getAsJsonObject() : new JsonObject(), ok ? null : "\"arguments\" must be a JSON object.")), false);
            }
            if (o.has("answer") && o.get("answer").isJsonPrimitive()) return new Reply(o.get("answer").getAsString(), List.of(), false);
        }
        return new Reply(text, List.of(), false);
    }

    private static JsonObject objectAt(String s, int from) {
        int depth = 0;
        boolean quoted = false;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quoted) { if (c == '\\') i++; else if (c == '"') quoted = false; }
            else if (c == '"') quoted = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) {
                try { return JsonParser.parseString(s.substring(from, i + 1)).getAsJsonObject(); } catch (RuntimeException e) { return null; }
            }
        }
        return null;
    }
}
