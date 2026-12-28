# VibeCraft 3.0: audit and implementation plan

Work branch `vibecraft`; checkpoint tag `vibecreator-2.0.0-checkpoint` (last VibeCreator state, build green).

## Audit (what was there)

- NeoForge 21.1.268, Minecraft 1.21.1, Java 21, ModDevGradle 2.0.152, Parchment. Mod id `vibecreator`, package `dev.vibecreator`. Keep all versions.
- Renamed twice before (`createpilot` -> `vibebuilding` -> `vibecreator`) with `DeferredRegister.addAlias`, config folder copy, Keychain fallback, `incompatible` entries in `neoforge.mods.toml`.
- AI: `AiBackend.run(Request, ToolRunner, cancelled)`; `AnthropicApiBackend` (raw JDK HTTP + SSE; no SDK because it clashes with Kotlin for Forge) and `ClaudeCodeBackend` (own CLI + per-task loopback `McpServer`). `PilotService` (one per server) owns `ToolRegistry`, running `AgentTask`, undo (`BuildHistory`), `TickQueue`. `ToolRunner` is already provider-neutral.
- Config `config/vibecreator/config.json` (`PilotConfig`), key in macOS Keychain (`CredentialStore`).
- Gear: `VibeCreatorGear` (armor, sword, immortality, creative tab), `VibeItems` (core, ingot, block, pickaxe, tablet), `Superman` (+ `SupermanFlight` client, mixins).
- UI: `ClaudeChatScreen`, `SetupScreen`, `Style`, `BuildOverlay`, `Selections`. `/claude` command.
- Tests: JUnit (Anthropic backend, MCP, parser) and GameTests in `PilotGameTests` (batches a-s). `ClientDemo` takes screenshots (`runClient -Pdemo=`).

Dev machine: 8 GB RAM (one game at a time), no Ollama or LM Studio, no API keys, no ffmpeg, Python without PIL. Provider adapters can only be tested against simulated servers here; say so.

## Decisions

1. **Mod id -> `vibecraft`**, package `dev.vibecraft`. Items `vibecraft:vibe_*`; aliases from all three old namespaces straight to the new ids. Copy config folder, read old Keychain entries, mark `vibecreator` incompatible. Keep key mapping name `key.vibecreator.chat` so custom bindings survive. Add vibe items as extra advancement criteria so progress returns on login.
2. **Commands**: same tree under `/claude`, `/vibe`, `/vibecraft`; the AI may use none of them.
3. **AI layer** (`dev.vibecraft.ai`): `AiProvider` interface, `AiProviders` registry, `AiConnection` (saved, no secrets), `ConnectionManager` (mod-level singleton, works without a world), `ModelRouter` (manual / task routing / fallback, private = local only), `Capabilities` (verified by a real one-tool probe), shared `Http` (stream, retry, cancel guard) and `AgentLoop` over a `ModelSession` per wire format. Text-JSON tool protocol for models without native tools. Adapters: Anthropic (keep existing loop), Claude Code (keep), OpenAI, Gemini, Ollama (native API: capabilities, num_ctx), LM Studio, custom OpenAI-compatible. Optional plan review by a second model.
4. **Keys** per connection: macOS Keychain, Windows DPAPI through JNA, Linux `secret-tool`, else environment variables only. Never in config, chat, logs.
5. **External MCP server**: opt-in, loopback, bearer token, same `ToolRegistry` through a session `AgentTask` that takes the single running-task slot and ends after 45 s idle (then undoable).
6. **Abilities**: one data component `vibecraft:modes` (map key -> value) + a registry of abilities per item with allowed values; one payload to change them, validated on the server; server policy in `config/vibecraft/equipment.json` (player elimination off by default, protected blocks, max sizes, permission level).
7. **Sword**: no huge damage number. Server-side elimination (health 0 + `die`, removal fallback, honest result), dragon parts resolved to the dragon; players only if allowed by config and permission.
8. **Armor**: per-piece abilities, Vibe Mode toggle on full set (immortality as before). Custom model with visor, reactor, thrusters + glow layer; blue main, red plasma on activation. Boots alone now give flight, so the old "no flight without helmet" test changes.
9. **World-changing gear** (shovel terrain, staff, wand) goes through the existing tools, `Builder`, and undo.
10. **Projectile** entity `energy_bolt` for bow, crossbow, staff. **Backpack** contents in SavedData by UUID (no duplication, no loss with the item). **Compass** waypoints in a component.
11. **Vibe Forge**: block + menu listing `vibecraft:forging` recipes, takes ingredients from the player's inventory on the server. Old crafting-table recipes stay.
12. **Textures** made by `tools/textures.py` (pure Python, reproducible).

## Phases

1 audit (done) · 2 rename · 3 AI providers · 4 setup · 5 armor · 6 equipment · 7 materials, forge, recipes · 8 UI polish · 9 QA, including loading a world made with VibeCreator 2.0.0.

## Progress

- [x] Phase 1 to 9 (see COMPATIBILITY.md for what is not tested with real services)
- [x] Phase 1
