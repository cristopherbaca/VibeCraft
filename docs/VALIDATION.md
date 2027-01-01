# Validation report, version 4.0.0

Run on 29 December 2026 on macOS with Java 21 (Temurin 21.0.13), Minecraft 1.21.1 and NeoForge 21.1.268, only in worlds made for the tests. "Passed" means that it was carried out and the effect was checked in the world or the client, not only in the answer.

| Suite | Result |
|---|---|
| `./gradlew build` with 59 unit tests | Passed |
| `./gradlew runGameTestServer -Pmods=none` | 45 of 45 passed |
| `./gradlew runGameTestServer` (Create and Aeronautics) | 45 of 45 passed |
| The built JAR alone in a `mods` folder of a GameTest server, with Rhino only inside it | 45 of 45 passed |
| `./gradlew runClient -Pdemo=runtime` | 15 of 15 checks passed |
| `-Pdemo=armor`, `-Pdemo=gear`, `-Pdemo=` | Ran to the end; the armor pictures, the settings screen and one flight picture were looked at |

`livePlatform` is among the 45, but does nothing without `-Plive`. It was not run live.

## Experiments

1 to 8 are in `RuntimeGameTests`. A real MCP client talks HTTP to the real MCP server inside a running game server.

| # | What was done | Result |
|---|---|---|
| 1. Discovery | `tools/list` holds every registered action (56 without other mods, 63 with), each with a description, an object schema and annotations; `list_actions` shows all modules; a denied action disappears from the list | Passed |
| 2. Inspection | Player context, environment with game rules, terrain | Passed |
| 3. Construction | Preview counted 64 blocks and changed none; floor, walls and a door in one `run_actions`; properties of a lamp; a hill of 5 blocks. Blocks compared in the world, then undone and compared again | Passed |
| 4. Creatures | A cow with 40 health, then twice the size, glowing and staying; a named cow was not removed after "no"; a guarding wolf attacked a husk | Passed |
| 5. Environment | Midnight, thunder and a game rule set and read from the world; wrong values refused. Explosions with and without broken blocks; lightning, particles and sound were accepted | Passed |
| 6. Scripts | Written, refused, approved, run, result read; listener, timer and own action used; reloaded with new behavior, exactly one listener left and the memory kept | Passed |
| 7. Errors | Broken JSON, 100,000 open brackets, wrong types, missing arguments, unknown actions, too large and too deep input, a handler that never ends, no player | Passed: each got a clear error, the server went on |
| 8. Permissions | Denied and "ask" with no and yes; AI control off stopped reading, building, rules and automations, and on brought them back | Passed |
| Mechanics | Damage prevented and doubled; healing, fall damage, knockback, natural spawns, drops and experience prevented | Passed |
| 9. Armor | Each piece alone and the full set on armor stands; the full set on a player from the front, both diagonals, the side and the back, by day and at night, and in flight | Passed by eye |

**Getting out of the sandbox** was tried with Java names, `getClass`, constructors, the `this` of functions and exception objects; nothing was reachable. Endless loops in a sort, a regular expression, a generator, recursion and `finally` were all stopped.

**In a real client** (`-Pdemo=runtime`): the opt-in question and "no", `/vibe on` and `/vibe off`, all player actions, a pig that follows the player, all client actions, an action registered by an event listener as another mod would. Afterwards the world was opened again: its script and rule were running. Opened a third time without the approvals, as a stranger's world would be, neither started.

## Problems found and fixed

- Scripts failed on threads outside the game, because Rhino looks for its parts through the thread's class loader. An error of that kind also got past the engine and cut the connection. Both fixed: the engine now answers every kind of failure.
- **A deadlock.** Creating a script and an automation at the same moment could make both wait forever, and the game with them. Found in review. A test now does this 1,500 times; it hung with the old code (confirmed in a thread dump) and passes now.
- `wait` ignored the time limit when the game ran faster than real time.
- First version of the armor: the lights of visor and chest looked like smiles, were twice as wide as planned, and the helmet was a plain cube.

## Not tested, and limits

- No language model used the new actions. They were called by a test client and by scripts.
- No dedicated server with several real players, no Windows or Linux, and not together with KubeJS or Remold.
- Memory use of scripts is not limited, only noticed when it runs out. There is no test for that.
- The creature behaviors `hostile` and `timid`, and the mechanics `block_break` and `item_use`, were not observed in the game.
- `/vibe undo` covers blocks and spawned creatures of a request, not changes to players, time or weather, and nothing that scripts and automations do later.

## Clean-up of 1 January 2027

The code was reorganized without new features, and everything in the first table was run again except the built JAR in a `mods` folder. There are now 75 unit tests, and `-Pdemo=runtime` has 16 checks. New tests cover damaged and hand-written saved files, Claude Code as a program (with a stand-in for it), shapes, argument checks and their messages, and cancelling an endless error reply. The tests for shapes and arguments were first run against the old code.

Defects found and fixed on the way:

- The settings screen never showed what the chosen access for outside programs means, or why it failed: the text was cleared at once. The runtime demo now checks this.
- One damaged automation or script could hide all others of the world.
- Nulls or impossible values in hand-written configuration could stop VibeCraft from starting.
- A crash while saving could leave half a file.
- With many waiting automations, one could be dropped and then never run again until a restart.
- A key that could not be read once, for example from a locked Keychain, counted as missing until a restart.
- An undo that failed half-way reported "Undo finished."
