# Development

Needs an internet connection for the first build; Gradle downloads Java 21 itself. In IntelliJ, open the folder and let Gradle import: it creates **Client**, **Server** and **GameTestServer** run configurations (use the bug icon to debug).

```
./gradlew build                          # JAR in build/libs, runs unit tests
./gradlew test                           # unit tests
./gradlew runClient                      # game with Create and Aeronautics
./gradlew runGameTestServer              # in-world tests
./gradlew runGameTestServer -Pmods=none  # the same without Create
./gradlew runGameTestServer -Pmods=all -Pwithout=create-central-kitchen
./gradlew runGameTestServer -Pmods=none -Plive   # real AI request through your own Claude Code
```

`./gradlew runClient -Pdemo="Build a cottage"` plays through the armor, the creative tab and a real AI build, and saves screenshots in `run/screenshots`. It uses your plan. `-Pdemo=armor` shows the armor from all sides, by day, at night, and piece by piece on armor stands. `-Pdemo=runtime` checks what needs a real player and client (opt-in, player and client actions, the settings screen, an action from another mod) and logs PASS or FAIL for each. With an empty `-Pdemo=` it plays the Superman flight instead, without AI: two walls and a dive through solid stone.

`-Pmods` is `none`, `create`, `aeronautics` (default) or `all`. Central Kitchen is left out of GameTests because its own test classes need another mod.

`-Plive` uses your plan. Without it `livePlatform` counts as passed but does nothing.

On a Mac with 8 GB, run one game at a time.

**Textures and item models** are drawn by a script: `python3 tools/textures.py` (plain Python). The armor's shape is in `ui/VibeArmorModel.java`; the script reads it and paints it, so run it after changing a box. Boxes of a pair are declared once, for the left side, and mirrored.

**Dependencies.** Mozilla Rhino (MPL 2.0, unmodified, from Maven Central) is packed into the JAR. Its version is `rhino_version` in `gradle.properties`.

**Look at everything once:** `./gradlew runClient -Pdemo=gear` takes screenshots of the equipment and all screens. `-Pdemo=open:<world>` opens a saved world and logs what became of its items and which behaviors started.

**How things should look** is written down in [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md). Colors come from `ui/Style.java` and the top of `tools/textures.py`, never from a single screen or item.

The plan of the 3.0 overhaul and its state: [docs/VIBECRAFT_PLAN.md](docs/VIBECRAFT_PLAN.md).
