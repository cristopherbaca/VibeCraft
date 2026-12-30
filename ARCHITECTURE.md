# Architecture

```
/vibe "…"  →  ClaudeCommand → PilotService → AiBackend ──(API, or Claude Code + McpServer)
                                     │              ↕ tool calls
                                     └── ToolRunner → ExecutionEngine → ActionRegistry → actions → TickQueue → world
```

| Package | Job |
|---|---|
| `command` | Command tree and prompt parsing |
| `agent` | `PilotService` (running task, undo, tools, system prompt), `AgentTask` (one request: limits, cancel, questions) |
| `ai` | Anthropic API loop and Claude Code backend |
| `mcp` | Local tool server for Claude Code |
| `action` | What can be done: the registry, permissions, and the event for other mods |
| `runtime` | The engine every action goes through, log, limits, automations, rules, client actions. See [docs/RUNTIME.md](docs/RUNTIME.md) |
| `script` | JavaScript in a sandbox. See [docs/SCRIPTING.md](docs/SCRIPTING.md) |
| `tool` | Argument schemas and JSON helpers |
| `world` | Reading, placing, undo history, tick-limited work queue |
| `game` | Game commands, players, creatures and their behavior, environment, registry search |
| `item`, `mixin` | Armor and tools; `Superman` (server side of the flight), `ui/SupermanFlight` (client side), and the flying pose |
| `discovery` | Mods, blocks, recipes, from the live registries |
| `integration` | Create and Aeronautics knowledge; loaded only if the mod is there |
| `skills`, `schematic`, `auth`, `config`, `ui` | Guides, `.nbt` files, keys, settings, setup screen and long chat input |

**Threads.** The AI and tools run on their own thread. Anything touching the world goes through `AgentTask.onServer` (short reads) or `TickQueue` (writes, at most 20 ms per tick).

**API client.** Plain JDK HTTP and Gson, not Anthropic's Java SDK: the SDK brings Kotlin and Jackson, which would clash with Kotlin for Forge inside the game.

**Flight.** Players move on their own client. Each tick `SupermanFlight` works out the blocks in the way, clears its own copy, and sends the list ahead of the movement; `Superman` checks and breaks them on the server, and sends back any it refuses.

## Adding an addon

Most need nothing: blocks, recipes, stress and settings are read from the game. For special behaviour, implement `ModIntegration` (actions, extra block facts, undo clean-up) and register it in `Integrations`, or from another mod with `Integrations.register(name, mods, factory)`. Refer to the addon's classes only inside that class, so the game still starts without it. To add only actions, listen to `RegisterActionsEvent` ([example](docs/RUNTIME.md#adding-actions-from-another-mod)). A guide in [SKILLS.md](SKILLS.md) is often enough.

## AI providers

`ai/AiProvider` lists models, tests a connection and opens a `ModelSession`. A session only translates: our messages and tools to one service's format and back. `SessionBackend` runs the loop for all of them, `ModelRouter` picks the connection, and `Connections` holds what is saved. A model without tool calls gets a `TextToolSession`. A new provider is one class and one line in `Providers`.

## Equipment

`Abilities` stores the switches of an item in one data component; the only packet that changes them is checked on the server. `GearPolicy` is what the server allows. `Elimination` ends a creature through its normal death. `AreaWork` breaks many blocks as the player, over several ticks. `ToolJobs` sends terrain and building work through the same `Builder` as the AI, so it can be undone. `Backpack` keeps contents in the world's data, not in the item. `VibeForge` has its own recipe type, `vibecraft:forging`.

`mcp/ExternalMcp` gives outside clients the same actions and checks as the AI in the game.
