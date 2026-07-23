# Discord Social SDK natives (not in Git)

This directory is where the Discord Social SDK redistributable lives for packaging into the mod JAR.

The native binaries are **not committed** to GitHub (they are ~1 GB+). Obtain them from Discord’s developer portal under your application’s Social SDK download, then place the tree here:

```text
src/client/resources/discordSDK/discord_social_sdk/
  bin/release/…   (desktop shared libraries)
  lib/release/…   (as shipped by Discord)
  …
```

On first launch the mod extracts the needed natives under the game directory (`blobcraft/`), then loads them via JNA. The Gradle `processClientResources` task already excludes debug/ARM/AAR artifacts from the JAR.

**Do not** commit Client Secrets or bot tokens next to this tree. Only the public Application (Client) ID is embedded in source (`DiscordClientId.java`).
