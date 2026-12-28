# VibeBuilding

Press **K** (or type `/claude`) to open the Claude window, and say what you want. Claude remembers the last few messages, so "make it taller" works. You can also use normal chat:

```
/claude "Build a small andesite bridge over this river"
```

The AI looks at the terrain, finds out which mods and blocks you have, plans, builds block by block, and checks the result. It knows Create, its addons, and Create Aeronautics vehicles.

For Minecraft 1.21.1 with NeoForge 21.1.268 or newer. Create and all addons are optional. VibeBuilding is not made or endorsed by Anthropic.

| Command | What it does |
|---|---|
| `/claude` | Open the Claude window |
| `/claude "text"` | Build. Write quotes inside the text as `\"`. |
| `/claude inspect "question"` | Look and answer, change nothing |
| `/claude setup` | Choose provider and model, enter or remove the key, test |
| `/claude status` | What is running |
| `/claude speed instant` | Building speed: `instant`, `normal` or `cinematic` |
| `/claude cancel` | Stop; keeps what is built so far |
| `/claude undo` | Restore the blocks from before the last request (10 steps, until the world closes) |
| `/claude confirm` | Say yes to a question, for example before a large removal |
| `/claude palette` | Which mods supply how many blocks |

## Watching it build

A glowing outline marks the site, and a small drone beams the blocks into place while the bar shows progress. The speed button in the window (or `/claude speed instant | normal | cinematic`) sets how long the show takes.

## Size

Claude builds big unless you ask for something small. One request can place up to 1,000,000 blocks, up to 512 blocks away from you, on a site of about 500 by 500. The site is loaded for the build even if it is beyond your view distance. Very large builds take longer and use more of your AI plan or credit. The limits are in `config/vibebuilding/config.json`.

## Items

All items are in the **VibeBuilding** creative tab, and all can be crafted. Recipes unlock in the recipe book.

| Item | Recipe | What it does |
|---|---|---|
| Blueprint Tablet | 6 amethyst shards, glass pane, redstone, iron ingot | Click two blocks to mark where Claude builds. Click the air to open the window. Sneak and click the air to clear the mark. |
| Vibe Core | Nether star, 4 netherite ingots, 4 diamond blocks | Makes ingots |
| Vibe Ingot | Vibe Core surrounded by 8 crying obsidian (makes 8) | Makes the gear; also works in beacons |
| Vibe Block | 9 Vibe Ingots | Glowing block; also works as a beacon base |
| Vibecoded Armor | Vibe Ingots in the usual armor shapes | See below |
| Vibecoded Sword | 2 Vibe Ingots, breeze rod | Kills in one hit. Right click: shockwave that kills monsters within 24 blocks. Sneak + right click: teleport where you look. |
| Vibecoded Pickaxe | 3 Vibe Ingots, 2 breeze rods | Mines instantly; sneak to dig 3x3 |

The **Vibecoded Armor** is by Cristopher Baca. The full set makes you immortal, even against `/kill` and the void (take a piece off to be mortal again), removes bad effects, and gives flight, elytra gliding (jump while falling; fireworks boost you), 100 health, speed, night vision and water breathing. Nothing breaks. Only the full set protects against the sword.

## Notes

While the AI is asking something, `/claude "text"` is your answer.

- [Install and set up](INSTALLATION.md) · [Problems](TROUBLESHOOTING.md) · [What is tested, and what is not](COMPATIBILITY.md)
- [Security and privacy](SECURITY.md) · [Write your own building guides](SKILLS.md)
- [Development](DEVELOPMENT.md) · [Architecture](ARCHITECTURE.md)
