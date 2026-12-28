# Troubleshooting

| Problem | Fix |
|---|---|
| "VibeBuilding is not set up yet" | `/claude setup` |
| The key is rejected | Create a new key and save it in `/claude setup`. Check that the API account has credit. |
| "Claude Code could not use the building tools" | Update Claude Code; check that security software allows local connections to 127.0.0.1. |
| Claude Code stops without an answer | Run `claude` in Terminal and sign in. |
| Unknown command `/claude` | On a server you need operator level 3. |
| The AI says a mod is missing | It only uses what is installed. Check `/claude palette`. |
| A vehicle will not assemble | Ask `/claude inspect "why does this vehicle not assemble?"`. Usual causes: missing honey glue, or glue touching the ground. |
| Vehicles shake or slide oddly very far out | Sable's physics loses precision millions of blocks from the centre of the world. Build closer in. |
| Undo did not bring back an animal or a picture | Undo restores blocks and their contents, and removes glue and vehicles the AI made. It does not restore other entities. |

Details are in `logs/latest.log`; search for `vibebuilding`. Keys are never written there.
