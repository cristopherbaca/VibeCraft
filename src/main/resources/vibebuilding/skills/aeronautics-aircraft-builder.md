---
id: aeronautics-aircraft-builder
name: Airplanes
description: Airplanes with real lift and thrust. Load with aeronautics-vehicle-builder.
version: 1
mods: create, sable, simulated, aeronautics
---
LIFT: flat create:<colour>_sail (facing=up). Lift per sail = 0.475 x airspeed, weight = mass x 11, so takeoff speed = mass x 11 / (0.475 x sails); analyze_vehicle calculates it. Aim below 20. Symmetric sails only give drag: use them for the tail fin.
THRUST: small propellers (aeronautics:wooden_propeller, andesite_propeller) give thrust = RPM and airflow = RPM/10, and lose thrust as speed nears airflow. aeronautics:propeller_bearing needs 2+ sails in front joined with SUPER glue, never honey glue: thrust = sails^1.5 x RPM x 0.2, airflow = sqrt(sails) x RPM x 0.05. Airflow must exceed takeoff speed. Start a bearing with an empty-hand use_item_on_block while it has rotation.
BALANCE: centre of mass slightly ahead of centre of lift, tailplane at the back, engines mirrored and pushing the same way: compare thrust_now signs.
SHAPE: pointed nose, tapered wings, glass cockpit, seats, landing gear that keeps propellers off the ground.
VERIFY: with engines on, inspect_vehicle must show running propellers and forward movement. Say whether takeoff was actually observed.
