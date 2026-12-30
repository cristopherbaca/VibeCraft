# Security and privacy

**Off until you allow it.** The first request asks whether the AI may act. `/vibe off` stops requests, scripts, automations, rules and outside programs at once. Each permission and each action can be allowed, asked about or denied: [docs/PERMISSIONS.md](docs/PERMISSIONS.md).

**What the AI can do.** Only what is in `ActionRegistry`: read and change the world near you, players, creatures, time and weather, look up blocks, recipes and mods, run game commands, read or write schematics by name, turn your camera and save a screenshot in your own screenshots folder, and write scripts. There is no action for shell commands, other files or Java code.

**Scripts** run in Mozilla Rhino without access to Java, files, processes or the network, with declared permissions and time limits, and only after you approved that exact version. They are limited, not perfectly isolated: they share the game's memory, and one with the permission `commands` can do nearly everything the AI can. Details: [docs/SCRIPTING.md](docs/SCRIPTING.md#what-keeps-a-script-inside). Scripts in a world from someone else do not start on their own.

**Log.** `logs/vibecraft/actions.jsonl` records every action with its caller, arguments (shortened) and result. It stays on your computer; turn it off with `actionLog`.

**Game commands** run with the permission of a command block (level 2; `/tick` is the one exception). Server administration needs more: operators, bans, kicks, the whitelist, saving and stopping. The AI cannot use `/vibe` either, so it cannot answer its own questions. Commands of other mods are available when those mods allow level 2.

**Checks on every call**, whatever the AI sends: size, rate, permission, argument types and ranges, block ids and properties against the live registry, build radius, block limits. Areas that are not loaded are refused. When one request would remove or replace more than 8,000 existing blocks, you are asked first. You are also asked before `/kill` hits more than 50 entities, or any player, pet or named creature. **Since version 2.0 the AI may use lava, fire, explosives, spawn eggs and command blocks**, and what those destroy cannot be undone. Keep a backup of worlds you care about.

**Who may use it.** The owner of a single-player world, and operators on servers.

**Keys.** Entered in a masked field in your own game, never in chat and never sent to a server. Stored in the macOS Keychain, encrypted for your account on Windows, or in the Linux keyring. If none is available, use an environment variable; VibeCraft does not fall back to a plain file. Keys are never written to config files or the log, are cut out of error messages, and are only sent to the address of their own connection, over HTTPS unless that address is on your computer.

**Subscriptions.** VibeCraft does not read browser cookies or login tokens of any provider. It uses official APIs with your key, or the unmodified Claude Code program.

**Claude Code.** Runs the unmodified program with your own sign-in. VibeCraft does not read, copy or store Claude credentials. Claude Code's own tools (terminal, files) are switched off for these runs.

**Local tool server.** Listens only on 127.0.0.1, needs a key, and refuses browsers. During a Claude Code request it runs with a new random port and key. The lasting one for outside MCP clients is off until you turn it on; its key is kept with your API keys. Outside programs pass the same checks as the AI, count as the running task, and can be undone.

**Several AIs.** One request goes to one AI. Others are only asked if you turn on fallbacks or teamwork. `/vibe private` never leaves your computer.

**Equipment.** The server decides everything: abilities, targets, ranges and block changes. A changed client can only ask. Eliminating players needs both the server setting and the permission level.

**What is sent to the AI provider you chose.** Your prompt and the tool results: coordinates, blocks, contents of inspected blocks (including sign text), the mod list, and when needed your player name, inventory and nearby creatures and players. Not your key data beyond authentication.

**World text is not trusted.** The AI is told to treat signs and books as scenery. That lowers the risk but cannot remove it; the checks above are the real limit. On a server with strangers, remember that the AI can read their signs and can run commands.
