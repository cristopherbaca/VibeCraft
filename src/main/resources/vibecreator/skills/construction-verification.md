---
id: construction-verification
name: Verification
description: How to check finished work. Load for every build.
version: 1
mods: 
---
Read the area with inspect_region and compare with the plan: symmetry, holes, floating parts, anything reported as not_as_requested.
Machines: check_kinetics must show turning parts, stress_used below stress_capacity and no assembly errors. Then test the function: insert a real item, wait, read get_block_entity.
Vehicles: analyze_vehicle before assembly, inspect_vehicle after it.
After three failed repairs of the same problem, stop and tell the player exactly what does not work.
