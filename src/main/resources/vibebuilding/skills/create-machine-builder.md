---
id: create-machine-builder
name: Create machines
description: Single machines: presses, mixers, saws, drills, crushers, pumps.
version: 1
mods: create
---
Presses and mixers work on a depot or basin exactly two blocks below, with one air block between. Their shaft (press) runs along the 'facing' axis, so a press on an east-west shaft faces east or west; mixers are driven by a cogwheel beside them. Hot mixing needs a blaze burner under the basin. Crushing wheels come in pairs turning towards each other. Saws and drills work on the block in front.
get_available_recipes shows the recipe type and so the machine.
Test with a real item on the depot, wait, and read the depot with get_block_entity.
