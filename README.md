# CreatePilot

Type what you want, and an AI builds it in your Minecraft world:

```
/claude "Build a small andesite bridge over this river"
```

The AI looks at the terrain, finds out which mods and blocks you have, plans, builds block by block, and checks the result. It knows Create, its addons, and Create Aeronautics vehicles.

For Minecraft 1.21.1 with NeoForge 21.1.268 or newer. Create and all addons are optional. CreatePilot is not made or endorsed by Anthropic.

| Command | What it does |
|---|---|
| `/claude "text"` | Build. Write quotes inside the text as `\"`. |
| `/claude inspect "question"` | Look and answer, change nothing |
| `/claude setup` | Choose provider and model, enter or remove the key, test |
| `/claude status` | What is running |
| `/claude cancel` | Stop; keeps what is built so far |
| `/claude undo` | Restore the blocks from before the last request (10 steps, until the world closes) |
| `/claude confirm` | Say yes to a question, for example before a large removal |
| `/claude palette` | Which mods supply how many blocks |

While the AI is asking something, `/claude "text"` is your answer.

- [Install and set up](INSTALLATION.md) · [Problems](TROUBLESHOOTING.md) · [What is tested, and what is not](COMPATIBILITY.md)
- [Security and privacy](SECURITY.md) · [Write your own building guides](SKILLS.md)
- [Development](DEVELOPMENT.md) · [Architecture](ARCHITECTURE.md)
