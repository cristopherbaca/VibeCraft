---
id: scripting
name: Scripting and lasting behavior
description: New behavior that keeps working after this request: reactions to events, timers, abilities, mini-games, new actions. Load before write_script.
version: 1
mods: 
---
Choose the simplest that works: set_mechanic for "more/less/no damage, drops, experience, spawns" (the only one that can prevent something); create_automation for fixed steps at a time or after an event; a script when it needs decisions, memory or arithmetic.
Workflow: write_script (id, permissions, source), run_script, read the result, log and error, correct, run_script again. inspect_script shows log and state later. Test the behavior once and tell the player how to stop it: /vibe behaviors stop ID.
JavaScript (ES6, no modules, no async, no Java, files or network). The only way out is the global vibe:
vibe.call(action, args) runs any action you know and returns its data; it throws an Error with .code and .message. Each action needs its permission in 'permissions'; list_actions shows which.
vibe.on(event, filter?, e => {...}) reacts. The fields of e are those listed at create_automation, plus dimension and pos. Filters compare for equality. Scripts hear of events afterwards and cannot cancel them.
vibe.every(ticks, fn), vibe.after(ticks, fn): 20 ticks are a second. Both and vibe.on return an id for vibe.off(id).
vibe.store.get(key, fallback), vibe.store.set(key, value): JSON that survives restarts, 64 KB. vibe.store.get("input") is the input of run_script. Variables are lost on reload.
vibe.action(name, description, {field: "string|integer|number|boolean|position", other: "integer?"}, args => result) adds an action you can call through run_actions at once.
vibe.log(...) for you, vibe.say(text) for the player. The value of the last expression is the result of run_script.
Limits: 5 s of computing at the start, 0.5 s per event, 500 actions per run, 64 listeners, timers and actions. After 20 errors in a row a script is stopped. Do not poll every tick; 20 ticks is enough for most things.
In an event, positions, ~ and the default player are those of the event; in a timer they are where the script was written.
Example, a double jump boost for whoever uses a feather (permissions: players):
vibe.on("item_use", {item: "minecraft:feather"}, e => {
  const last = vibe.store.get("last_" + e.player, 0), now = Date.now();
  if (now - last < 5000) return;
  vibe.store.set("last_" + e.player, now);
  vibe.call("modify_player", {player: e.player, effects: [{id: "minecraft:jump_boost", level: 6, seconds: 5}]});
});
