---
id: create-mechanical-systems
name: Create rotation
description: Shafts, cogs, gearboxes, belts, stress and speed. Load for anything that turns.
version: 1
mods: create
---
Look up parts with get_block_details: rotation_axis, stress_impact_per_rpm, stress_capacity_per_rpm.
Shafts connect along their axis. Small cogs side by side turn at the same speed, reversed. A large cog meshes diagonally with a small one, which turns twice as fast. Two sources fighting on one network break parts.
Stress = sum of impact x RPM. create:creative_motor is the simplest source: setting 0 is its RPM, up to 256 either way.
Belts: place two parallel shafts, then use create:belt_connector on the first and on the second.
Always finish with check_kinetics.
