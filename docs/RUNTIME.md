# The action runtime

Everything the AI, an outside program, a script or an automation does in the game is an **action**. All of them go through one engine, so the same checks apply to everyone.

```
AI in the game ─┐
MCP client ─────┤
Script ─────────┼→ ExecutionEngine ─→ ActionRegistry ─→ handler ─→ server thread / TickQueue ─→ world
Automation ─────┘        │                                    └──→ ClientBridge ─→ the player's own game
                         └→ AuditLog
```

| Class | Job |
|---|---|
| `action/ActionRegistry`, `Action`, `Permission` | What exists: name, module, description, input schema, permission, traits, handler |
| `runtime/ExecutionEngine` | Checks and carries out one call. Never throws: the answer is a result or an error with a code |
| `runtime/SessionActions` | `list_actions`, `run_actions`, `preview_action`, `get_action_history` |
| `runtime/Automations`, `Mechanics`, `GameEvents` | Behavior without code: steps at a time or after an event, and rules that change the game's own numbers |
| `runtime/ClientBridge`, `ui/ClientActions` | The few actions that run in the player's client |
| `script/ScriptManager`, `ScriptInstance`, `Sandbox` | JavaScript, see [SCRIPTING.md](SCRIPTING.md) |

## Actions

An action's unique id is `module.name`. Callers use the name alone, which is unique, too, because AI services do not allow dots in tool names. `list_actions` returns this list from the running game.

| Module | Actions (permission, when it is not `read`) |
|---|---|
| `world` | `survey_terrain`, `inspect_region`, `get_block_entity`, `get_player_context`; `place_blocks_batch`, `fill_region`, `remove_blocks`, `copy_structure`, `shape_terrain`, `set_block_properties`, `use_item_on_block` (build) |
| `schematic` | `list_schematics`, `save_schematic`; `place_schematic` (build) |
| `player` | `get_player_attributes`; `modify_player`, `give_items`, `set_player_slot`, `teleport_player`, `send_message` (players) |
| `entity` | `inspect_entity`; `spawn_entities`, `modify_entity`, `remove_entities` (entities) |
| `environment` | `get_environment`; `set_environment`, `trigger_world_event` (environment) |
| `game` | `get_player_status`, `find_entities`, `search_registry`, `get_command_help`; `run_commands` (commands) |
| `automation` | `list_behaviors`; `create_automation`, `remove_behavior` (automation) |
| `mechanics` | `set_mechanic` (mechanics) |
| `script` | `write_script`, `run_script`, `inspect_script`, `stop_script` (scripts) |
| `client` | `get_client_view`, `set_client_view`, `take_screenshot` (client) |
| `session` | Plan, progress, questions, building guides, and the four of `SessionActions` |

More come from `discovery` (blocks, recipes, mods) and, when those mods are installed, `create` and `aeronautics`.

**Creature behaviors** (`modify_entity`, `behavior`): `stay`, `follow`, `guard`, `hostile`, `timid`, on top of the creature's own AI. They are kept in a tag on the creature and survive a restart. Creatures that think with the newer "brain" system, such as villagers, follow them only loosely.

## What the engine checks

In this order; the first failure is the answer.

1. AI control is on (`ai_control_off`).
2. The arguments are not too large or too deeply nested (`too_large`).
3. Not too many actions per minute (`rate_limited`).
4. The action exists (`unknown_action`).
5. The caller may use it (`permission_denied`), see [PERMISSIONS.md](PERMISSIONS.md). With `ask`, the player is asked once per request.
6. The arguments fit the schema: type, range, required and unknown fields (`bad_input`).
7. Large building needs an accepted plan.
8. The handler runs, with a time limit (`timeout`). Work that is still waiting for the game when the time is over is dropped.

Any exception in a handler becomes `internal`, is written to the log, and the game goes on. Handlers run on the caller's thread and touch the world only through `AgentTask.onServer` or `TickQueue`, so no AI call blocks a tick.

## MCP

The protocol is unchanged: `tools/list` and `tools/call` over HTTP on 127.0.0.1 with a key. The list is made from the registry on every call. Actions set to `deny` are not in it, and actions that a script adds while running are. `annotations` tell clients what only reads and what is destructive. A failed call has `isError: true` and this text:

```json
{"error": {"code": "bad_input", "message": "The game rule randomTickSpeed cannot be \"fast\"."}}
```

Several steps in one call, stopping at the first failure:

```json
{"name": "run_actions", "arguments": {"steps": [
  {"action": "set_environment", "args": {"time": "night", "weather": "clear"}},
  {"action": "spawn_entities", "args": {"type": "minecraft:wolf", "at": [10, 64, 5], "behavior": "guard"}}
]}}
```

`preview_action` counts what a building action would change, without changing it.

## Automations and mechanics

```json
{"name": "create_automation", "arguments": {
  "id": "diamond_party", "description": "Fireworks sound when someone finds diamonds",
  "on_event": "block_break", "filter": {"block": "minecraft:diamond_ore"}, "cooldown_ticks": 20,
  "steps": [{"action": "send_message", "args": {"text": "{player} found diamonds!"}}]}}

{"name": "set_mechanic", "arguments": {
  "id": "soft_landing", "description": "Half fall damage for players",
  "mechanic": "fall_damage", "factor": 0.5, "match": {"entity": "minecraft:player"}}}
```

An automation hears of an event afterwards, on its own thread. If it is still busy, it skips the event. Text from players that is put into a longer text loses quotes, brackets, `@` and control characters first. Rules are applied within the event and can therefore prevent it (factor 0).

Both are saved in `<world>/vibecraft/automations.json` and start again with the world, if they were approved on this computer.

## Adding actions from another mod

VibeCraft does not have to know the mod. The event is fired on the game bus when a world starts:

```java
NeoForge.EVENT_BUS.addListener((RegisterActionsEvent e) ->
    e.registry().in("mymod", Permission.BUILD).add("charge_crystal", "Charges a crystal of My Mod.",
        Schema.object().req("at", Schema.pos(), "").opt("amount", Schema.integer(1, 100), "Default 10"),
        (task, args) -> task.onServer(() -> {
            task.checkBuild(Json.pos(args, "at"));
            // change the world here
            return Json.object("ok", true);
        }), Action.Trait.DESTRUCTIVE));
```

Names must be new; a duplicate is an error at start. Throw `ToolException(code, message)` for mistakes the caller can correct. Use the event only in a class that is loaded when VibeCraft is installed. For guides, extra block facts and undo clean-up there is still `ModIntegration`, see [ARCHITECTURE.md](../ARCHITECTURE.md).

## What can change while the game runs

| | While running | How |
|---|---|---|
| Blocks, creatures, players, time, weather, game rules | Yes | Actions |
| Reactions to events, timers, abilities, new actions for the AI | Yes | Scripts and automations, reloaded without a restart |
| Damage, healing, drops, experience, knockback, natural spawns | Yes, by a factor | `set_mechanic` |
| Recipes, loot tables, tags | With a data pack and `/reload`, not through VibeCraft | Minecraft |
| New kinds of blocks, items or creatures | **No** | NeoForge freezes the registries during start, and clients and servers must agree on them |
| VibeCraft's own Java classes | **No**, not in the released mod | See below |

**Java classes.** We measured what the standard Java 21 (Temurin 21.0.13) allows through `Instrumentation.redefineClasses`: the body of an existing method can be replaced; adding a method or a field is refused. It also needs a Java agent. That would give whoever controls it the whole program, past every permission here. So VibeCraft ships no class transformation, and nothing depends on it.

**Tools that were considered**

- **KubeJS** is a complete mod with its own script folders, start-up phases and fork of Rhino, not a library to embed. VibeCraft would have required two more mods and could not have limited what a script reaches in the way described in [SCRIPTING.md](SCRIPTING.md). Both can be installed together by design, because the packages differ; this was not tested.
- **Remold** reloads classes for developers. According to its documentation, changes beyond method bodies need the JetBrains Runtime. It can be useful while working on VibeCraft, is not part of it, and was not tested here.
- **MixinRuntime** changes the inner workings of Mixin while the game runs. Its compatibility is unknown, so it is not used. Ordinary mixins are applied when a class is loaded and cannot be added later.
