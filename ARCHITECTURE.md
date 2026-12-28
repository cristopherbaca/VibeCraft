# Architecture

```
/claude "…"  →  ClaudeCommand → PilotService → AiBackend ──(API, or Claude Code + McpServer)
                                     │              ↕ tool calls
                                     └── ToolRunner → ToolRegistry → tools → TickQueue → world
```

| Package | Job |
|---|---|
| `command` | Command tree and prompt parsing |
| `agent` | `PilotService` (running task, undo, tools, system prompt), `AgentTask` (one request: limits, cancel, questions) |
| `ai` | Anthropic API loop and Claude Code backend |
| `mcp` | Local tool server for Claude Code |
| `tool` | Tool definitions and argument checks |
| `world` | Reading, placing, undo history, tick-limited work queue |
| `game` | Game commands, player status, creatures, registry search |
| `item`, `mixin` | Armor and tools; `Superman` (server side of the flight), `ui/SupermanFlight` (client side), and the flying pose |
| `discovery` | Mods, blocks, recipes, from the live registries |
| `integration` | Create and Aeronautics knowledge; loaded only if the mod is there |
| `skills`, `schematic`, `auth`, `config`, `ui` | Guides, `.nbt` files, keys, settings, setup screen and long chat input |

**Threads.** The AI and tools run on their own thread. Anything touching the world goes through `AgentTask.onServer` (short reads) or `TickQueue` (writes, at most 20 ms per tick).

**API client.** Plain JDK HTTP and Gson, not Anthropic's Java SDK: the SDK brings Kotlin and Jackson, which would clash with Kotlin for Forge inside the game.

**Flight.** Players move on their own client. Each tick `SupermanFlight` works out the blocks in the way, clears its own copy, and sends the list ahead of the movement; `Superman` checks and breaks them on the server, and sends back any it refuses.

## Adding an addon

Most need nothing: blocks, recipes, stress and settings are read from the game. For special behaviour, implement `ModIntegration` (tools, extra block facts, undo clean-up) and register it in `Integrations`, or from another mod with `Integrations.register(name, mods, factory)`. Refer to the addon's classes only inside that class, so the game still starts without it. A guide in [SKILLS.md](SKILLS.md) is often enough.
