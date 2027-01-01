# Troubleshooting

| Problem | Fix |
|---|---|
| "VibeCraft is not set up yet" | `/vibe setup` |
| "AI control is off" | Answer yes, or `/vibe on`. After an update to 4.0 you are asked once. |
| "... is not allowed here" | An entry in `config/vibecraft/config.json` denies it, or a word there is misspelled. See [permissions](docs/PERMISSIONS.md). |
| A script or automation does nothing | `/vibe behaviors` shows whether it runs. New, changed or copied ones need `/vibe behaviors approve <id>`. Ask the AI to inspect it; it can read the script's log. |
| The key is rejected | Create a new key and save it in `/vibe setup`. Check that the API account has credit. |
| "Claude Code could not use the building tools" | Update Claude Code; check that security software allows local connections to 127.0.0.1. |
| Claude Code stops without an answer | Run `claude` in Terminal and sign in. |
| Unknown command `/vibe` | On a server you need operator level 3. |
| The AI says a mod is missing | It only uses what is installed. Check `/vibe palette`. |
| A vehicle will not assemble | Ask `/vibe inspect "why does this vehicle not assemble?"`. Usual causes: missing honey glue, or glue touching the ground. |
| Vehicles shake or slide oddly very far out | Sable's physics loses precision millions of blocks from the centre of the world. Build closer in. |
| Undo did not bring back an animal or a picture | Undo restores blocks and their contents, and removes glue, vehicles and creatures the AI made. It does not restore other entities, or take back commands such as `/give` or `/time`. |
| Flying does not smash anything | Wear all four armor pieces, tap space twice, then hold sprint **and** forward. |
| Punching does nothing special | Your hand must be empty, and you must be flying. |
| "Offline" although the AI works elsewhere | Open `/vibe connections`, press *Check all*, and read the message. Local programs have to be running before you press *Reconnect*. |
| A local model answers but builds nothing | Choose a larger model that supports tools, and give it more context in the connection's settings. |
| An MCP client cannot connect | Turn it on in *Settings*, copy the access again, and keep the world open. Someone who may use `/vibe` has to be in the world. |
| The sword does not kill a player | That is the default. See `eliminatePlayers` in `config/vibecraft/equipment.json`. |
| R, V, G or B do something else | Another mod uses the same key. Change it in Controls under VibeCraft. |
| Connections are gone, and there is a `config/vibecraft/connections.json.broken` | The file was not valid JSON and was set aside. Repair it and put it back, or run `/vibe setup`. Keys are not in it and are not lost. |
| Automations are gone, and the world's `vibecraft` folder has an `automations.json.broken` | Entries in the file were damaged. VibeCraft kept a copy under that name and went on with the others. Close the world, repair the copy, and put it in place of `automations.json`. |

Details are in `logs/latest.log`; search for `vibecraft`. Keys are never written there.
