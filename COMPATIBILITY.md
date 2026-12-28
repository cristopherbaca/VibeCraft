# Compatibility

Built for Minecraft 1.21.1, NeoForge 21.1.268, Java 21. Every mod below is optional.

| Mod | Minecraft | Loader | Version | Requires | Status with CreatePilot | Source | Checked |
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

Platform of 25 blocks and undo; rejecting bad blocks, positions and tools; cancel part-way and undo; mechanical press turning iron into a sheet; vehicle assembled, pushed by its propeller, removed by undo; schematic save and place; reading all 3,702 blocks of the installed mods; the /claude commands; the armor set and sword; and two real AI requests through Claude Code: the platform, and a furnished cottage asked for in the Claude window.

## Not tested yet

- A real request with an Anthropic API key (only tested against a simulated server)
- Typing long prompts in normal chat, by hand
- AI-designed factories, terrain flattening, trains, aircraft that fly stably, helicopters, airships and cars
- Multiplayer servers, and the JAR inside a CurseForge profile

## Known problems (found in review, not fixed yet)

Use a test world or a backup until these are fixed.

- The AI may click with almost any item, including lava and fire. Undo cannot fully reverse that.
- Vehicle assembly does not apply the block limits or ask before moving many blocks.
- The large-removal question can be missed: it looks at one step at a time and ignores blocks replaced by other blocks.
- Extreme coordinates can get past the size check and use up all memory.
- Chunks that are not loaded are not refused, which can freeze the game for seconds.
- Belts cannot be placed, because the connector forgets the first shaft between clicks.
- If an undo fails with an error, building and undo stay blocked until the world is reopened.
- With an API key: a cut-off tool call, a stalled connection or an overload during a reply can stop or hang a build.

## Known limits

- Create trains are assembled in the station's own screen, so the last step is yours.
- Placing a schematic does not restore machine contents or settings.
- Schematic Gen is not integrated: no mod or documented interface by that name was found. Create .nbt files work directly.
