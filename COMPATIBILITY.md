# Compatibility

Built for Minecraft 1.21.1, NeoForge 21.1.268, Java 21. Every mod below is optional.

| Mod | Minecraft | Loader | Version | Requires | Status with VibeCraft | Source | Checked |
|---|---|---|---|---|---|---|---|
| create | 1.21.1 | NeoForge | 6.0.10+mc1.21.1 | none | Tested: machine test, stress, settings, recipes | [Modrinth](https://modrinth.com/mod/create) | 2026-12-27 |
| create-aeronautics | 1.21.1 | NeoForge | 1.3.3+mc1.21.1 | create, sable | Tested: assembly, sails, propeller thrust. Stable flight, helicopters, airships and cars not tested | [Modrinth](https://modrinth.com/mod/create-aeronautics) | 2026-12-27 |
| sable | 1.21.1 | NeoForge | 2.0.7+mc1.21.1 | none | Tested: assembly, movement, removal | [Modrinth](https://modrinth.com/mod/sable) | 2026-12-27 |
| create-steam-n-rails | 1.21.1 | NeoForge | 1.8.2+neoforge-mc1.21.1 | create | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/create-steam-n-rails) | 2026-12-27 |
| createaddition | 1.21.1 | NeoForge | neoforge-1.21.1-1.7.2 | create | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/createaddition) | 2026-12-27 |
| create-new-age | 1.21.1 | NeoForge | 1.2.0+mc1.21.1 | create | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/create-new-age) | 2026-12-27 |
| create-big-cannons | 1.21.1 | NeoForge | 5.11.7 | rpl, create | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/create-big-cannons) | 2026-12-27 |
| copycats | 1.21.1 | NeoForge | 3.0.11+mc.1.21.1-neoforge | create | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/copycats) | 2026-12-27 |
| create-enchantment-industry | 1.21.1 | NeoForge | 2.4.2 | create, create-dragons-plus | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/create-enchantment-industry) | 2026-12-27 |
| create-central-kitchen | 1.21.1 | NeoForge | 2.6.2b | create-dragons-plus, create | Not tested. Its own test classes stop it starting in the development environment | [Modrinth](https://modrinth.com/mod/create-central-kitchen) | 2026-12-27 |
| slice-and-dice | 1.21.1 | NeoForge | 4.3.4 | create, kotlin-for-forge | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/slice-and-dice) | 2026-12-27 |
| create-deco | 1.21.1 | NeoForge | 2.2.0 | create | Loads; blocks found and described. Special machines not tested | [Modrinth](https://modrinth.com/mod/create-deco) | 2026-12-27 |
| rpl | 1.21.1 | NeoForge | 2.1.2 | none | Loads (library) | [Modrinth](https://modrinth.com/mod/rpl) | 2026-12-27 |
| create-dragons-plus | 1.21.1 | NeoForge | 1.11.9 | create | Loads (library) | [Modrinth](https://modrinth.com/mod/create-dragons-plus) | 2026-12-27 |
| kotlin-for-forge | 1.21.1 | NeoForge | 5.14.0 | none | Loads (library) | [Modrinth](https://modrinth.com/mod/kotlin-for-forge) | 2026-12-27 |

Everything except Central Kitchen was started together, as a server and as a client. Other addons are found automatically from their dependencies and registries.

## Tested in a running game

Platform of 25 blocks and undo; rejecting bad blocks, positions and tools; cancel part-way and undo; mechanical press turning iron into a sheet; vehicle assembled, pushed by its propeller, removed by undo; schematic save and place; reading all 3,702 blocks of the installed mods; the /vibe commands; the armor set; Superman flight in the real client at 80 blocks a second through two walls and a dive through solid stone, smashing a chest, craters and launched creatures; running, refusing and undoing game commands; items and settings from VibeBuilding; 87,846 blocks built and undone 300 blocks beyond the loaded area; the sword, its shockwave and where its teleport lands; the pickaxe; marking an area with the tablet; every recipe; a Create belt made in two clicks; refusing huge boxes and unloaded areas; and five real AI requests through Claude Code: the platform, a small cabin, a watchtower, a furnished cottage asked for in the Claude window, and (in 2.0) golden apples, two named horses and a sunset. Another request, a 120 by 120 castle, was stopped by the test's 7 minute limit while it was still building.

**Version 4.0.** 45 game tests pass without other mods and with the Create and Aeronautics set, and 75 unit tests. What was tried, with results and limits: [docs/VALIDATION.md](docs/VALIDATION.md).

**Version 3.0.** 37 game tests pass without other mods and with the Create and Aeronautics set. They cover the sword against totems, absorption and resistance, player protection, veins, trees, farming, terrain with undo, bolts, shield, gauntlet, wand, backpack, forge, compass, ability checks, Vibe Mode, the AI chat with fallback, and an outside MCP client. A world saved with 2.0.0 opens with its armor, sword, blocks and chest contents. The provider adapters are tested against simulated services.

## Not tested yet

- **The new actions of 4.0 with a real AI.** They were driven by an MCP client and by scripts, not by a language model.
- **4.0 on a dedicated server with other players,** and together with KubeJS.
- **Real AI services with 3.0.** Claude Code was tried live. No live request was made to the Claude API, OpenAI, Gemini, Ollama or LM Studio.
- **Storing keys on Windows and Linux.** Only the macOS Keychain was tried.
- **The equipment with several real players,** and with creatures of other mods that refuse to die.

- How the flight looks to other players, and smashing on a server with land protection mods
- Long AI requests that mix many commands, such as mini games
- A real request with an Anthropic API key (only tested against a simulated server)
- Typing long prompts in normal chat, by hand
- AI-designed factories, terrain flattening, trains, aircraft that fly stably, helicopters, airships and cars
- Multiplayer servers, and the JAR inside a CurseForge profile

## Known limits

- Undo restores blocks and removes spawned creatures. It does not take back changes to players, existing creatures, time, weather or game rules.
- `/vibe undo` does not cover what scripts and automations do later on their own.
- `trigger_world_event` with `break_blocks` cannot be undone.
- Undo does not take back most commands, nor anything smashed or punched while flying.
- The AI builds in the dimension the player was in when they asked. After it takes you to another one, make a new request to build there.
- Undo restores blocks, but not water that has already flowed away from where the AI used a bucket.
- Before it has a plan, the AI only sees loaded chunks. The planned site is then loaded, up to 512 blocks away. For something farther, go there first.
- Undo remembers the last 10 requests, or fewer when they add up to more than 1.5 million blocks.
- Create trains are assembled in the station's own screen, so the last step is yours.
- Placing a schematic does not restore machine contents or settings.
- Schematic Gen is not integrated: no mod or documented interface by that name was found. Create .nbt files work directly.
