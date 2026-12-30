package dev.vibecraft.action;

import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;

/** The complete list of things the AI can do. Anything not registered here is impossible for it. */
public final class ActionRegistry {
    /** Sorted, so that the list an AI sees is the same every time and services can cache it. */
    private final Map<String, Action> actions = new ConcurrentSkipListMap<>();

    /** Registers actions that share a module and a permission. */
    public final class Group {
        private final String module;
        private final Permission permission;
        private final Action.Side side;

        private Group(String module, Permission permission, Action.Side side) {
            this.module = module;
            this.permission = permission;
            this.side = side;
        }

        /** @throws IllegalStateException for a name that is taken or that AI services would refuse */
        public Action add(String name, String description, Schema schema, Action.Handler handler, Action.Trait... traits) {
            if (!name.matches("[a-z][a-z0-9_]{0,63}")) throw new IllegalStateException("Action names are a-z, 0-9 and _, at most 64: " + name);
            Set<Action.Trait> set = EnumSet.noneOf(Action.Trait.class);
            set.addAll(List.of(traits));
            Action a = new Action(module, name, description, schema.build(), permission, side, set, handler);
            if (actions.putIfAbsent(name, a) != null) throw new IllegalStateException("Duplicate action " + name);
            return a;
        }
    }

    public Group in(String module, Permission permission) { return new Group(module, permission, Action.Side.SERVER); }

    /** Actions that the player's own game carries out. */
    public Group client(String module, Permission permission) { return new Group(module, permission, Action.Side.CLIENT); }

    public Collection<Action> all() { return actions.values(); }

    /** @return null when there is none */
    public Action find(String name) { return actions.get(name); }

    public Action require(String name) {
        Action a = actions.get(name);
        if (a == null) throw new ToolException("unknown_action", "Unknown tool " + (name.length() > 80 ? name.substring(0, 80) + "..." : name) + ". list_actions shows what exists.");
        return a;
    }

    public void remove(String name) { actions.remove(name); }
}
