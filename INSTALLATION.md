# Installation

1. In CurseForge, open a **Minecraft 1.21.1 / NeoForge 21.1.268+** profile.
2. Click **⋮ → Open Folder**, open `mods`, and copy in `build/libs/vibecraft-neoforge-1.21.1-4.0.0.jar`.
3. For machines and vehicles, also install Create, Sable and Create Aeronautics. Tested versions are in [COMPATIBILITY.md](COMPATIBILITY.md).
4. Start the game, open a world and run `/vibe setup`.

## Connecting the AI

Press **K**. The setup asks for a provider, how to reach it, and a model, and tests it. You can save as many as you like.

| Provider | What you need |
|---|---|
| Claude, OpenAI, Gemini | An API key from the provider's own console. **API use is billed separately.** A ChatGPT, Claude or Google AI subscription does not include it unless the provider says so. |
| Ollama, LM Studio | The program running on your computer with a model that can use tools. No key, no cost. VibeCraft finds it by itself. |
| Custom API | The address of any OpenAI-compatible service, its key if it has one, and extra headers if it needs them |
| Claude Code | The `claude` program installed and signed in. Connected by itself when nothing else was set up. VibeCraft starts it and never sees your login; your plan's limits apply. |

Models are read from the provider, so new ones appear by themselves. Models that cannot call tools can still build: VibeCraft then asks for the calls as text and checks them the same way, but small models make more mistakes.

Requests to `claude-opus-5-6` need Anthropic's 30-day data retention. If it declines a request, the API may answer with another Claude model.

## Servers

Put the JAR on the server and on every player's computer. Start it once, then write `config/vibecraft/connections.json` on the server:

```json
{"active": "main", "connections": [{"id": "main", "provider": "openai", "name": "OpenAI", "model": "<model id>"}]}
```

`provider` is `anthropic`, `openai`, `gemini`, `ollama`, `lmstudio`, `custom` or `claude-code`; `custom` also needs `baseUrl`. Never write a key into this file. Set it as an environment variable: `VIBECRAFT_KEY_MAIN` (for the id `main`), or the provider's usual one such as `OPENAI_API_KEY`. Only operators (level 3) may use `/vibe`.

## Outside programs (MCP)

In *Settings* you can let MCP clients on the same computer use the game's tools: only look, or also build. It is off at first, and it needs AI control to be on (`/vibe on`). *Copy access* puts the address and key on your clipboard for your client. The port is `externalMcpPort` in `connections.json`.

## Settings

`config/vibecraft/config.json`: effort, turn limit, build radius, block limits, blocks per tick, confirmation threshold, permission level, progress messages, and what the AI may do ([permissions and limits](docs/PERMISSIONS.md)). `config/vibecraft/equipment.json`: what the equipment may do, protected blocks, and permission levels. Restart the world after editing.

## Coming from VibeCreator, VibeBuilding or CreatePilot

VibeCraft is the new name of all three. Delete the old JAR from the mods folder; the game does not start with both. Worlds, items, settings, guides and a saved Claude key are kept (a key from CreatePilot has to be entered again). Advancements start over.
