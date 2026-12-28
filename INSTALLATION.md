# Installation

1. In CurseForge, open a **Minecraft 1.21.1 / NeoForge 21.1.268+** profile.
2. Click **⋮ → Open Folder**, open `mods`, and copy in `build/libs/vibecreator-neoforge-1.21.1-2.0.0.jar`.
3. For machines and vehicles, also install Create, Sable and Create Aeronautics. Tested versions are in [COMPATIBILITY.md](COMPATIBILITY.md).
4. Start the game, open a world and run `/claude setup`.

## Connecting the AI

**Anthropic API key (default).** Create a key at <https://platform.claude.com>. API use is billed separately, per use: a Claude Pro subscription does not include it. The key is stored in the macOS Keychain.

**Claude Code on this Mac (optional).** Appears if Claude Code is installed. VibeCreator starts the normal `claude` program with your own sign-in; your plan's limits apply. VibeCreator never sees your login.

Requests to `claude-opus-5-6` need Anthropic's 30-day data retention. If it declines a request, the API may answer with another Claude model.

## Servers

Put the JAR on the server and on every player's computer (the armor set needs both). Then start it once, set `"provider": "api"` in `config/vibecreator/config.json`, set the `ANTHROPIC_API_KEY` environment variable and restart. Only operators (level 3) may use `/claude`. On a computer without the macOS Keychain, use the environment variable too.

## Settings

`config/vibecreator/config.json`: model, effort, turn limit, build radius, block limits, blocks per tick, confirmation threshold, permission level, progress messages. Restart the world after editing.

## Coming from VibeBuilding or CreatePilot

VibeCreator is the new name of both. Delete the old `vibebuilding-….jar` or `createpilot-….jar` from the mods folder; the game does not start with both. Your settings, guides and items in your worlds are kept, and so is an API key saved in VibeBuilding. One saved in CreatePilot has to be entered again with `/claude setup`. A changed key for opening the window has to be set again in Controls, and advancements start over.
