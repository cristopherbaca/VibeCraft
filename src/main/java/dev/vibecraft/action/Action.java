package dev.vibecraft.action;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vibecraft.agent.AgentTask;

import java.util.Set;

/** One operation the AI, a script or an automation may perform: what it is called, what it takes, what it needs and what it does. */
public final class Action {
    /** Runs on the thread of the caller, never on the server thread, and hops to the server thread itself; see {@link AgentTask#onServer}. */
    @FunctionalInterface
    public interface Handler { JsonElement call(AgentTask task, JsonObject args) throws Exception; }

    /** Where the work happens. The server decides about everything in the world; the client only about its own window. */
    public enum Side { SERVER, CLIENT }

    public enum Trait {
        /** Large building work: needs submit_plan first. */
        NEEDS_PLAN,
        /** Changes blocks only through {@link dev.vibecraft.world.Builder}, so preview_action can say what it would do. */
        PREVIEW,
        /** May destroy things that undo cannot bring back. Only a hint for the client; the checks are in the action. */
        DESTRUCTIVE,
        /** Available in inspections although it is not READ, because it checks each call by itself. */
        GUARDS_ITSELF,
        /** Runs other actions or waits for the player. Each of those has its own time limit. */
        NO_TIMEOUT,
        /** Part of a conversation with the AI; pointless or unsafe in scripts and automations. */
        CONVERSATION
    }

    private final String module, name, description;
    private final JsonObject schema;
    private final Permission permission;
    private final Side side;
    private final Set<Trait> traits;
    private final Handler handler;
    private String returns = "";

    Action(String module, String name, String description, JsonObject schema, Permission permission, Side side, Set<Trait> traits, Handler handler) {
        this.module = module;
        this.name = name;
        this.description = description;
        this.schema = schema;
        this.permission = permission;
        this.side = side;
        this.traits = traits;
        this.handler = handler;
    }

    /** Describes the fields of the result. Only while registering. */
    public Action returns(String text) { returns = text; return this; }

    /** Unique, e.g. "world.fill_region". */
    public String id() { return module + "." + name; }
    public String module() { return module; }
    /** What callers use. Also unique, because AI services allow no dots in names. */
    public String name() { return name; }
    public String description() { return returns.isEmpty() ? description : description + " Returns " + returns + "."; }
    public JsonObject schema() { return schema; }
    public Permission permission() { return permission; }
    public Side side() { return side; }
    public boolean is(Trait t) { return traits.contains(t); }
    public Handler handler() { return handler; }
    public boolean reads() { return permission == Permission.READ; }
}
