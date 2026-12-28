# VibeCreator

An AI agent inside Minecraft. Press **K** (or type `/claude`) to open the window, and ask for anything: build a castle, find a village and take me there, give me enchanted gear, start a zombie battle, make it night. Claude remembers the last few messages, so "make it taller" works. You can also use normal chat:

```
/claude "Build a small andesite bridge over this river"
```

**In the game** it acts as a game master. It can run any game command, also those of your other mods and in survival worlds without cheats: items, creatures, teleporting, time, weather, effects, game rules, scoreboards and more. It sees your inventory, your surroundings and the creatures near you.

**Building**, it looks at the terrain, finds out which mods and blocks you have, plans, builds block by block, and checks the result. It knows Create, its addons, and Create Aeronautics vehicles.

**It cannot** invent new kinds of blocks, items or creatures, walk or fight with your character, react within a second, or manage a server (bans, operators).

For Minecraft 1.21.1 with NeoForge 21.1.268 or newer. Create and all addons are optional. VibeCreator is not made or endorsed by Anthropic.

| Command | What it does |
|---|---|
| `/claude` | Open the Claude window |
| `/claude "text"` | Build or do something. Write quotes inside the text as `\"`. |
| `/claude inspect "question"` | Look and answer, change nothing |
| `/claude setup` | Choose provider and model, enter or remove the key, test |
| `/claude status` | What is running |
| `/claude speed instant` | Building speed: `instant`, `normal` or `cinematic` |
| `/claude cancel` | Stop; keeps what is built so far |
| `/claude undo` | Restore the blocks from before the last request and remove what it summoned (10 steps, until the world closes). Other effects of commands stay. |
| `/claude confirm` | Say yes to a question, for example before a large removal or killing pets |
| `/claude palette` | Which mods supply how many blocks |

## Watching it build

A glowing outline marks the site, and a small drone beams the blocks into place while the bar shows progress. The speed button in the window (or `/claude speed instant | normal | cinematic`) sets how long the show takes.

## Size

Claude builds big unless you ask for something small. One request can place up to 1,000,000 blocks, up to 512 blocks away from you, on a site of about 500 by 500. The site is loaded for the build even if it is beyond your view distance. Very large builds take longer and use more of your AI plan or credit. The limits are in `config/vibecreator/config.json`.

## Items

All items are in the **VibeCreator** creative tab, and all can be crafted. Recipes unlock in the recipe book.

| Item | Recipe | What it does |
|---|---|---|
| Blueprint Tablet | 6 amethyst shards, glass pane, redstone, iron ingot | Click two blocks to mark where Claude builds. Click the air to open the window. Sneak and click the air to clear the mark. |
| Vibe Core | Nether star, 4 netherite ingots, 4 diamond blocks | Makes ingots |
| Vibe Ingot | Vibe Core surrounded by 8 crying obsidian (makes 8) | Makes the gear; also works in beacons |
| Vibe Block | 9 Vibe Ingots | Glowing block; also works as a beacon base |
| VibeCreator Armor | Vibe Ingots in the usual armor shapes | See below |
| VibeCreator Sword | 2 Vibe Ingots, breeze rod | Kills in one hit. Right click: shockwave that kills monsters within 24 blocks. Sneak + right click: teleport where you look. |
| VibeCreator Pickaxe | 3 Vibe Ingots, 2 breeze rods | Mines instantly; sneak to dig 3x3 |

The **VibeCreator Armor** is by Cristopher Baca. The full set makes you immortal, even against `/kill` and the void (take a piece off to be mortal again), removes bad effects, and gives Superman flight, 100 health, speed, night vision and water breathing. Nothing breaks. Only the full set protects against the sword.

## Flying like Superman

Wear the full armor set and tap space twice to hover. Then:

- **Hold sprint and move forward** to fly where you look, up to 80 blocks a second. You smash through everything except bedrock and other unbreakable blocks, and throw monsters aside.
- **Punch with an empty hand** while flying: blocks burst into a crater, creatures are launched.
- **Without sprint** you fly normally and break nothing.

Smashed blocks turn to dust; chests and machines drop themselves and their contents. **`/claude undo` does not bring back what you smash**, so let go of sprint near your own builds.

## Notes

While the AI is asking something, `/claude "text"` is your answer.

- [Install and set up](INSTALLATION.md) · [Problems](TROUBLESHOOTING.md) · [What is tested, and what is not](COMPATIBILITY.md)
- [Security and privacy](SECURITY.md) · [Write your own building guides](SKILLS.md)
- [Development](DEVELOPMENT.md) · [Architecture](ARCHITECTURE.md)
