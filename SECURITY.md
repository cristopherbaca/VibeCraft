# Security and privacy

**What the AI can do.** Only call the tools in `ToolRegistry`: read the world near you, look up blocks, recipes and mods, place and remove blocks, click blocks, and read or write schematics by name. There is no tool for shell commands, files, Java code or server commands.

**Checks on every call**, whatever the AI sends: argument types and ranges, block ids and properties against the live registry, build radius, block limits. Areas that are not loaded are refused. So are command blocks, spawn eggs, lava buckets, explosives and fire starters. When one request would remove or replace more than 8,000 existing blocks, you are asked first.

**Who may use it.** The owner of a single-player world, and operators on servers.

**Keys.** Entered in a masked field in your own game, never in chat and never sent to a server. Stored in the macOS Keychain. Never written to the config file or log.

**Claude Code.** Runs the unmodified program with your own sign-in. VibeBuilding does not read, copy or store Claude credentials. Claude Code's own tools (terminal, files) are switched off for these runs.

**Local tool server.** Only runs during a Claude Code request, only on 127.0.0.1, with a new random token each time, and refuses browsers.

**What is sent to Anthropic.** Your prompt and the tool results: coordinates, blocks, contents of inspected blocks (including sign text) and the mod list. Not your account name or key data beyond authentication.

**World text is not trusted.** The AI is told to treat signs and books as scenery. That lowers the risk but cannot remove it; the checks above are the real limit.
