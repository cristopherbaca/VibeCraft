# VibeCraft

An AI agent inside Minecraft, and a set of equipment to match. Press **K** (or type `/vibe`) and ask for anything: build a castle, find a village and take me there, give me enchanted gear, start a zombie battle, make it night. It remembers the last few messages, so "make it taller" works. You can also use normal chat:

```
/vibe "Build a small andesite bridge over this river"
```

**Bring your own AI.** Claude, OpenAI, Gemini, Ollama, LM Studio, any OpenAI-compatible service, or Claude Code on your computer. Save several and switch at any time. If Claude Code is installed and signed in, VibeCraft uses it without any setup. Otherwise the setup helps you connect one the first time you open the window.

**In the game** it acts as a game master. It can run any game command, also those of your other mods and in survival worlds without cheats: items, creatures, teleporting, time, weather, effects, game rules, scoreboards and more. It sees your inventory, your surroundings and the creatures near you.

**Building**, it looks at the terrain, finds out which mods and blocks you have, plans, builds block by block, and checks the result. It knows Create, its addons, and Create Aeronautics vehicles.

**Behavior that stays.** "Give me a jump boost when I use a feather", "ring a bell when a creeper comes near spawn", "no fall damage in this world": the AI writes small scripts, automations and rules that keep working after the request and after a restart. You see what a script may do before it runs, and `/vibe behaviors` lists and stops them. [More](docs/SCRIPTING.md)

**You are in control.** The AI may do nothing until you allow it once. `/vibe off` stops everything immediately, and every kind of action can be allowed, asked about or denied. [Permissions](docs/PERMISSIONS.md)

**It cannot** invent new kinds of blocks, items or creatures, change Java code, walk or fight with your character, or manage a server (bans, operators). [What can change while the game runs](docs/RUNTIME.md#what-can-change-while-the-game-runs)

For Minecraft 1.21.1 with NeoForge 21.1.268 or newer. Create and all addons are optional. VibeCraft is not made or endorsed by Anthropic, OpenAI, Google or any other AI provider.

| Command | What it does |
|---|---|
| `/vibe` | Open the window |
| `/vibe "text"` | Build or do something. Write quotes inside the text as `\"`. |
| `/vibe inspect "question"` | Look and answer, change nothing |
| `/vibe setup` | Connect an AI |
| `/vibe connections` | All saved AIs: switch, test, change, remove |
| `/vibe use <id>` | Switch to another saved AI |
| `/vibe private "text"` | Ask only an AI that runs on your computer |
| `/vibe reconnect`, `/vibe settings` | Check the connection; choose by task, fallbacks, teamwork, outside programs |
| `/vibe on`, `/vibe off` | Whether the AI may act. Off stops requests, scripts, automations and rules at once |
| `/vibe behaviors` | What keeps working in this world; add `approve`, `stop` or `remove` and a name |
| `/vibe history` | The latest actions, and who did them |
| `/vibe status` | What is running |
| `/vibe speed instant` | Building speed: `instant`, `normal` or `cinematic` |
| `/vibe cancel` | Stop; keeps what is built so far |
| `/vibe undo` | Restore the blocks from before the last request and remove what it summoned (10 steps, until the world closes). Other effects of commands stay. |
| `/vibe confirm` | Say yes to a question, for example before a large removal or killing pets |
| `/vibe palette` | Which mods supply how many blocks |

`/vibecraft` and the old `/claude` do the same.

## Watching it build

A glowing outline marks the site, and a small drone beams the blocks into place while the bar shows progress. The speed button in the window (or `/vibe speed instant | normal | cinematic`) sets how long the show takes.

## Size

The AI builds big unless you ask for something small. One request can place up to 1,000,000 blocks, up to 512 blocks away from you, on a site of about 500 by 500. The site is loaded for the build even if it is beyond your view distance. Very large builds take longer and use more of your AI plan or credit. The limits are in `config/vibecraft/config.json`.

## Vibe Armor

| Piece | On its own |
|---|---|
| Helmet | Night vision, endless air, scan: outlines creatures and lists the nearest ores |
| Chestplate | Much less damage, healing, no fire or explosion damage |
| Leggings | Speed, faster digging, high jumps |
| Boots | Flight, no fall damage, high steps, fast swimming |

The suit is a matte black exoskeleton: separate plates over a slim flexible layer, with visible joints and pistons at the elbows, hips, knees and ankles, a back unit and an optic beside the visor. Its thin lights stay dim until you use it. The full set powers **Vibe Mode**: a field runs over the suit once, its lights brighten, and you are immune to damage, bad effects, knockback and hunger, with 100 health. **V** switches it on and off. The armor is by Cristopher Baca.

## Equipment

| Item | What it does |
|---|---|
| Absolute Verdict (sword) | One hit ends any creature. Right click: shockwave, slash or beam. Sneak + right click: teleport. |
| Infinite Excavation (pickaxe) | Instant; areas up to 7x7 or 5x5x5, whole veins, Fortune or Silk Touch |
| Nature Breaker (axe) | Whole trees with leaves, areas |
| Terrain Architect (shovel) | Areas; flattens, levels or clears ground up to 33x33 |
| World Reclaimer (hoe) | Harvests, replants, tills and grows up to 9x9 |
| Vibe Shears | Leaves in large areas, whole herds |
| Vibe Bow, Vibe Crossbow | Energy instead of arrows: explosive, teleport, lightning, piercing, triple |
| Absolute Defense (shield) | Blocks from all sides, throws hits back; sneak + right click: barrier for 10 seconds. It unfolds a field of light while it blocks |
| Reality Manipulator (staff) | Bolts, lightning, teleport, hills, basins, placing, banishing |
| Digital Control (gauntlet) | Grab and throw, pull, push, lift, collect, use distant blocks, pulse |
| Architect's Tool (wand) | Mark an area, then fill, replace, walls, clear, copy, turn, paste, save, ask the AI, undo |
| World Navigator (compass) | Remembers places, finds structures, travels, returns |
| Infinite Storage (backpack) | 432 slots kept with the world, so they survive losing the item |
| Blueprint Tablet | Marks where the AI builds |

**R** switches the mode of the item in your hand (sneak + R: its second setting), **G** opens all settings, **B** opens the backpack. All keys can be changed in Controls. `/vibe undo` also takes back what the shovel, staff and wand changed, but not what pickaxe, axe or hoe took.

**Making it.** Shards come from amethyst, lapis and redstone, and from chests in dungeons and ruins. With alloy, a crystal, obsidian and an iron block you build a **Vibe Forge**. It shows every recipe and takes the materials from your inventory, and it strengthens bow, crossbow, staff and gauntlet with Energy Cells. Armor, sword, pickaxe and tablet can still be made at a crafting table as before.

**On a server** `config/vibecraft/equipment.json` decides what is allowed. The sword never eliminates players unless the server turns that on *and* the attacker has the permission level.

## Flying like Superman

Wear the full armor set and tap space twice to hover. Then:

- **Hold sprint and move forward** to fly where you look, up to 180 blocks a second. You smash through everything solid, bedrock included, and throw monsters aside. Below the bedrock is the void: the full set protects you there, so just fly back up.
- **Punch with an empty hand** while flying: blocks burst into a crater, creatures are launched.
- **Without sprint** you fly normally and break nothing.

Smashed blocks turn to dust; chests and machines drop themselves and their contents. **`/vibe undo` does not bring back what you smash**, so let go of sprint near your own builds.

## Notes

While the AI is asking something, `/vibe "text"` is your answer.

- [Install and set up](INSTALLATION.md) · [Problems](TROUBLESHOOTING.md) · [What is tested, and what is not](COMPATIBILITY.md)
- [Security and privacy](SECURITY.md) · [Write your own building guides](SKILLS.md)
- [How it works, and adding your own actions](docs/RUNTIME.md) · [Scripts](docs/SCRIPTING.md) · [Permissions](docs/PERMISSIONS.md) · [Test report](docs/VALIDATION.md)
- [Design system](docs/DESIGN_SYSTEM.md) · [Development](DEVELOPMENT.md) · [Architecture](ARCHITECTURE.md)
