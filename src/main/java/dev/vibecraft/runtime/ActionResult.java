package dev.vibecraft.runtime;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import dev.vibecraft.tool.Json;

/**
 * The outcome of one action. Codes of failures: failed (the action could not do it; the message says why), bad_input,
 * unknown_action, ai_control_off, permission_denied, rate_limited, too_large, timeout, cancelled, internal.
 */
public record ActionResult(boolean ok, String code, String message, JsonElement data) {
    public static ActionResult ok(JsonElement data) { return new ActionResult(true, "ok", "", data == null ? JsonNull.INSTANCE : data); }
    public static ActionResult error(String code, String message) { return new ActionResult(false, code, message == null ? "" : message, JsonNull.INSTANCE); }

    /** The result itself, or {"error": {"code", "message"}}. */
    public JsonElement json() { return ok ? data : Json.object("error", Json.object("code", code, "message", message)); }
}
