---
id: aeronautics-vehicle-builder
name: Physics vehicles
description: Assembly, glue, mass, engines and controls for every Aeronautics vehicle; also cars and trucks.
version: 1
mods: create, sable, simulated, aeronautics
---
ASSEMBLY: 1 build clear of the ground, on a temporary stand. 2 cover all blocks with overlapping apply_honey_glue boxes (max 24 long) free of terrain. 3 attach simulated:physics_assembler to the hull (face=floor on top, face=wall on a side). 4 analyze_vehicle until block count and balance are right. 5 remove the stand. 6 assemble_vehicle. 7 use the returned offset for later clicks. 8 inspect_vehicle. Leave it parked with power off unless asked.
POWER: create:creative_motor, setting 0 = RPM. simulated:<colour>_portable_engine gives 32 RPM, 64 superheated, shaft on its 'facing' side, setting 0 = direction; use create:creative_blaze_cake on it once for endless fuel, twice to superheat.
CONTROL: simulated:throttle_lever gives an analog signal; simulated:steering_wheel outputs precise rotation; simulated:analog_transmission slows a line with redstone; simulated:directional_gearshift passes rotation only while one side is powered; simulated:swivel_bearing turns a glued section such as a rudder. Seats: create:<colour>_seat.
MASS: look up physics_mass, prefer light blocks, stay symmetrical.
CARS (offroad): at least four offroad:wheel_mount facing outwards, each with a tire item inserted by use_item_on_block. Rotation drives, redstone from above brakes, redstone at the sides steers. Both sides must push the same way.
