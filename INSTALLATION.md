# Installation

1. In CurseForge, open a **Minecraft 1.21.1 / NeoForge 21.1.268+** profile.
2. Click **⋮ → Open Folder**, open `mods`, and copy in `build/libs/createpilot-neoforge-1.21.1-0.4.1.jar`.
3. For machines and vehicles, also install Create, Sable and Create Aeronautics. Tested versions are in [COMPATIBILITY.md](COMPATIBILITY.md).
4. Start the game, open a world and run `/claude setup`.

## Connecting the AI

**Anthropic API key (default).** Create a key at <https://platform.claude.com>. API use is billed separately, per use: a Claude Pro subscription does not include it. The key is stored in the macOS Keychain.

**Claude Code on this Mac (optional).** Appears if Claude Code is installed. CreatePilot starts the normal `claude` program with your own sign-in; your plan's limits apply. CreatePilot never sees your login.

Requests to `claude-opus-5-6` need Anthropic's 30-day data retention. If it declines a request, the API may answer with another Claude model.

## Servers

Put the JAR on the server and on every player's computer (the armor set needs both). Then start it once, set `"provider": "api"` in `config/createpilot/config.json`, set the `ANTHROPIC_API_KEY` environment variable and restart. Only operators (level 3) may use `/claude`. On a computer without the macOS Keychain, use the environment variable too.

## Settings

`config/createpilot/config.json`: model, effort, turn limit, build radius, block limits, blocks per tick, confirmation threshold, permission level, progress messages. Restart the world after editing.
