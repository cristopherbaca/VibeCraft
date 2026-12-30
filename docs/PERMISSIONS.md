# Permissions and limits

**The AI may do nothing until you say so.** The first request asks; `/vibe on` and *Settings → AI control of this game* do the same. `/vibe off` stops everything at once: the running request, all scripts, automations and rules, and outside programs. What is already built stays, and `/vibe undo` still works.

## Per permission and per action

In `config/vibecraft/config.json`; restart the world after editing. Everything not listed is `allow`.

```json
"aiControl": true,
"permissions": { "commands": "ask", "players": "deny" },
"actions": { "trigger_world_event": "deny" }
```

| Value | Meaning |
|---|---|
| `allow` | Without asking |
| `ask` | You are asked once per request. Automations are asked about when they are created |
| `deny` | Never; the AI is not even told about the action |

Any other word counts as `deny`, so a typing mistake never opens anything. An entry in `actions` wins over `permissions`.

| Permission | Allows to |
|---|---|
| `read` | look at the world, players and registries |
| `build` | change blocks |
| `commands` | run game commands. **This includes most of the others,** because commands can change players, creatures and time |
| `players` | change players: items, effects, attributes, position |
| `entities` | spawn, change and remove creatures |
| `environment` | change time, weather, difficulty and game rules |
| `automation` | act later or when something happens |
| `mechanics` | change game rules such as damage and drops |
| `scripts` | write and run scripts |
| `client` | use the camera and screenshots of the player's own game |

To keep the AI from changing players, deny both `players` and `commands`.

## Questions before large or lasting changes

- Removing or replacing more than `confirmRemovalAbove` existing blocks (8,000)
- Removing pets, named creatures or more than 50 creatures
- Every new or changed script (`confirmScripts`), with the list of what it may do

Answer with `/vibe confirm` or `/vibe "no"`. Scripts and automations cannot ask, so such steps fail there.

## Limits

| Setting | Default | |
|---|---|---|
| `maxActionsPerMinute` | 600 | For each kind of caller: AI, outside programs, scripts, automations |
| `actionTimeoutSeconds` | 300 | One action |
| `maxBehaviors` | 64 | Scripts, automations and rules in one world |
| `scriptStartMs`, `scriptEventMs` | 5000, 500 | Computing time of a script when it starts, and for each event |
| `maxBlocksPerEvent` | 4096 | Blocks that one run of a script or automation may change |
| `actionLog` | true | Write `logs/vibecraft/actions.jsonl` |

`/vibe history` shows the latest actions. The log file has all of them: time, caller, action, arguments (shortened), result, duration and blocks changed.

## Worlds from other people

Approvals are fingerprints in `config/vibecraft/approved.json`, not in the world. Scripts and automations that come with a downloaded world, or that were changed on disk, do not start. `/vibe behaviors` lists them; `/vibe behaviors approve <id>` starts one. Read it first: scripts are plain text in `<world>/vibecraft/scripts`.
