# Scripts

A script gives a world new behavior without a restart: it reacts to events, runs on timers, keeps numbers, and can add actions for the AI. Usually the AI writes it ("make feathers give a jump boost"); you can also edit the file.

Each script is two files in `<world>/vibecraft/scripts`: `id.js`, and `id.json` with its description, permissions and stored values.

```js
// permissions: players
vibe.on("item_use", {item: "minecraft:feather"}, e => {
  const last = vibe.store.get("last_" + e.player, 0), now = Date.now();
  if (now - last < 5000) return;
  vibe.store.set("last_" + e.player, now);
  vibe.call("modify_player", {player: e.player, effects: [{id: "minecraft:jump_boost", level: 6, seconds: 5}]});
});
```

## The API

| | |
|---|---|
| `vibe.call(action, args)` | Runs any [action](RUNTIME.md) and returns its data. Failure throws an `Error` with `code` and `message` |
| `vibe.on(event, filter?, fn)` | Calls `fn(e)` after the event. The filter compares fields for equality |
| `vibe.every(ticks, fn)`, `vibe.after(ticks, fn)` | Timers; 20 ticks are a second |
| `vibe.off(id)` | Ends a listener or timer; the three above return its id |
| `vibe.store.get(key, fallback)`, `.set(key, value)` | JSON that survives reloads and restarts, up to 64 KB. `"input"` holds the input of `run_script` |
| `vibe.action(name, description, inputs, fn)` | A new action for the AI. Inputs are `string`, `integer`, `number`, `boolean` or `position`, with `?` when optional |
| `vibe.log(...)`, `vibe.say(text)` | For the script's log (`inspect_script`), and for the player |

The language is JavaScript as Mozilla Rhino 1.9 understands it: ES6 with arrow functions, `let`, destructuring, template strings, `Map` and `Set`. No modules, no `async`.

**Events:** `player_join`, `player_leave`, `player_respawn`, `player_chat`, `player_change_dimension`, `block_break`, `block_place`, `block_use`, `item_use`, `item_pickup`, `entity_hurt`, `entity_death`, `entity_spawn`, `advancement`. Each has `dimension` and `pos`; the description of `create_automation` lists the other fields. Scripts hear of events afterwards and cannot prevent them. For that there is `set_mechanic`.

## Life of a script

1. `write_script` saves it and checks the syntax. A mistake is answered with its line.
2. `run_script` asks the player, runs it, and returns the value of the last expression and the log. On an error nothing stays registered.
3. If it has listeners, timers or actions, it keeps running, also after the world is opened again.
4. `write_script` and `run_script` again replace it: old listeners are gone, stored values stay.
5. `stop_script`, `/vibe behaviors stop <id>` or `/vibe off` ends it. After 20 errors in a row it is stopped.

What a script changes in the world cannot be taken back with `/vibe undo`.

After editing a file by hand: `/vibe behaviors approve <id>` starts the new version.

## What keeps a script inside

- **No Java.** Rhino runs without its Java bridge, and a filter hides every class. The script never holds a Java object: one function passes text out and text back.
- **No files, processes, network or class loading.** None of these exist in the script's world.
- **Only declared permissions,** shown to the player before the first run. What the configuration denies stays denied. Scripts cannot write or start scripts, create automations or ask questions.
- **Approval belongs to the exact text** and its permissions. Any change needs a new one.
- **Limits:** 5 s of computing at the start and 0.5 s for each event (waiting for the game does not count), 500 actions and 4,096 changed blocks per run, 64 listeners, timers and actions, 128 waiting events, 64 KB of source. An endless loop is stopped, also inside `finally`, a sort or a regular expression.
- **Own thread.** A slow script misses events; the game does not wait for it.

**This is not a perfect sandbox,** and no JavaScript engine inside the game can be one. Script and game share one process: a script can use a lot of memory before it is stopped, and a mistake in Rhino itself could open a way out. A script with the permission `commands` can do nearly everything the AI can. Approve only scripts you would also run as a command block.
