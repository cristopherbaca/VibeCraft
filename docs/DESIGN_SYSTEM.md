# VibeCraft design system

What would a developer wear and use, living inside Minecraft with full access to it? Discreet, nearly black equipment that looks engineered, and software that stays out of the way. **Powerful, never loud.**

The code of record: `ui/Style.java` for the interface, the tokens at the top of `tools/textures.py` for textures, `ui/VibeArmorModel.java` for the armor's shape. Change a value there, not in a single screen or item.

## Color

| Token | Value | Use |
|---|---|---|
| Base | `#08090B` | Screens |
| Surface | `#101216` | Fields, lists, message containers |
| Raised | `#15181E` | Buttons, selected rows |
| Hover | `#1C2028` | Pointer over something |
| Line | `#20242C` | Borders and dividers, always 1 pixel |
| Slot | `#3A414E` | Behind items, lighter because the equipment is dark |
| Text / Dim / Faint | `#E8EAF0` / `#858B98` / `#5A606C` | Content / labels / hints |
| Blue | `#398BFF` | The main action, focus, selection |
| Cyan | `#33D9FF` | Live: working, active, energy |
| Violet | `#8968FF` | Secondary: local models, modes |
| Green, Amber, Red | `#4FB58A`, `#D6A34A`, `#D9565F` | Success, warning, error. Never decoration |

One accent per element. No gradients between accents, no moving borders.

## The status triad

Three single lights in a row, cyan, blue, violet, are the signature. They sit in the header of every screen, on the temple of the helmet, down the spine of the armor and on the body of every tool. They are the only place where all three colors meet.

## Materials

| Name | Where |
|---|---|
| Shell, matte black composite | Outer plates, bodies of tools |
| Graphite, smooth and slightly lighter | Joints, guards, second layer |
| Weave, darkest | Flexible parts, grips |
| Metal, dark and brushed | Working edges and moving parts: blades, tips, pistons, bearings, soles |
| Glass, midnight blue | Visor, screens, crystals |

Surfaces are matte. A single lighter pixel marks an upper edge; nothing is chrome, gold or white.

## Light

- Light shows a function: an edge that cuts, a core that runs, a sole that lifts. If it shows nothing, it is off.
- One pixel wide on items, a quarter of a model unit on armor. Never a filled surface.
- At rest the armor's lines are dim. They brighten while flying, and briefly when Vibe Mode starts.

## Armor

An exoskeleton, not a knight and not a robot. Three layers: the weave lies close to the body; plates stand off it, each with a gap to the next; joints, pistons and the back unit show in between. Mass sits at the shoulders, forearms and shins. Waist, upper arms and ankles stay slim, and nothing is wider than the shoulders. Each limb has at most one light on each plate, and no light curves like a smile. The optic beside the visor is on the right only.

## Equipment

Straight lines, chamfered corners, compact proportions. Tools share one handle: weave grip, graphite collar, triad. Each must be recognizable by its outline alone at 16 pixels. No horns, spikes, wings, gems or curves for ornament.

## Interface

- **Type:** Minecraft's font without shadow. Titles and content in Text, labels in Dim. No capitals for emphasis.
- **Spacing:** steps of 4. Screen margin 12, header 24, controls 18 high with 4 between.
- **Panels:** Base with a 1 pixel Line, square corners with the corner pixel cut. No glow.
- **Buttons:** Raised with a Line border. The main action has a blue border and blue text; destructive ones turn red only under the pointer.
- **Icons:** 9 by 9 pixels, one color, Dim unless active.
- **Status:** a 3 pixel dot and a word. Green ready, cyan working, amber needs attention, red failed, Faint unknown.

## Motion

Hover fades in about a tenth of a second. Work is shown by one thin moving line. Nothing else moves by itself. In the world, particles are few and small and belong to a moment: switching, hitting, flying fast.
