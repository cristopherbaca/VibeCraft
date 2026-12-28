# Security and privacy

**What the AI can do.** Only call the tools in `ToolRegistry`: read the world near you, your status and inventory, nearby creatures, look up blocks, recipes and mods, place and remove blocks, click blocks, run game commands, and read or write schematics by name. There is no tool for shell commands, files or Java code.

**Game commands** run with the permission of a command block (level 2; `/tick` is the one exception). Server administration needs more: operators, bans, kicks, the whitelist, saving and stopping. The AI cannot use `/claude` either, so it cannot answer its own questions. Commands of other mods are available when those mods allow level 2.

**Checks on every call**, whatever the AI sends: argument types and ranges, block ids and properties against the live registry, build radius, block limits. Areas that are not loaded are refused. When one request would remove or replace more than 8,000 existing blocks, you are asked first. You are also asked before `/kill` hits more than 50 entities, or any player, pet or named creature. **Since version 2.0 the AI may use lava, fire, explosives, spawn eggs and command blocks**, and what those destroy cannot be undone. Keep a backup of worlds you care about.

**Who may use it.** The owner of a single-player world, and operators on servers.

**Keys.** Entered in a masked field in your own game, never in chat and never sent to a server. Stored in the macOS Keychain. Never written to the config file or log.

**Claude Code.** Runs the unmodified program with your own sign-in. VibeCreator does not read, copy or store Claude credentials. Claude Code's own tools (terminal, files) are switched off for these runs.

**Local tool server.** Only runs during a Claude Code request, only on 127.0.0.1, with a new random token each time, and refuses browsers.

**What is sent to Anthropic.** Your prompt and the tool results: coordinates, blocks, contents of inspected blocks (including sign text), the mod list, and when needed your player name, inventory and nearby creatures and players. Not your key data beyond authentication.

**World text is not trusted.** The AI is told to treat signs and books as scenery. That lowers the risk but cannot remove it; the checks above are the real limit. On a server with strangers, remember that the AI can read their signs and can run commands.
