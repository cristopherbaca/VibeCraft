# Building guides (runtime skills)

Guides teach the AI how a kind of build works. It sees the short descriptions, and loads a full guide only when it fits. Twelve are built in: structure-planning, construction-verification, terrain-modification, redstone-engineer, create-mechanical-systems, create-machine-builder, create-factory-designer, create-train-builder, aeronautics-vehicle-builder, aeronautics-aircraft-builder, aeronautics-helicopter-builder, aeronautics-airship-builder.

## Add your own

Save a `.md` file in `config/vibebuilding/skills/` and reopen the world. No code needed. A file with the id of a built-in guide replaces it.

```
---
id: windmill-builder
name: Windmills
description: Wind-powered Create generators. Load when the player wants wind power.
version: 1
mods: create
---
Purpose, blocks to look up, order of work, tools to use, how to check it works, known limits.
```

`mods` lists mod ids that must be installed; otherwise the guide is hidden. Write facts you have tested, and tell the AI to look blocks up rather than listing many ids. Custom guides are instructions to the AI, so only install ones you trust. The tool checks in [SECURITY.md](SECURITY.md) still apply.
