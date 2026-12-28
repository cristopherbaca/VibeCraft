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

`./gradlew runClient -Pdemo="Build a cottage"` plays through the armor, the creative tab and a real AI build, and saves screenshots in `run/screenshots`. It uses your plan. With an empty `-Pdemo=` it plays the Superman flight instead, without AI: two walls and a dive through solid stone.

`-Pmods` is `none`, `create`, `aeronautics` (default) or `all`. Central Kitchen is left out of GameTests because its own test classes need another mod.

`-Plive` uses your plan. Without it `livePlatform` counts as passed but does nothing.

On a Mac with 8 GB, run one game at a time.
