# Blobcraft

Client-side [Fabric](https://fabricmc.net/) mod for **Minecraft 26.2** that brings Discord into the game: direct messages, friends, rich presence, voice, linked guild channels, and nearby-player lobby invites — all rendered with Minecraft’s own UI. No external Discord desktop overlay process is required.

**Documentation (GitHub Pages):** after Pages is enabled from the `/docs` folder, browse the site from this repository’s Pages URL. Locally, open [`docs/index.html`](docs/index.html).

**Repository:** [github.com/AedanBoi/Blobcraft](https://github.com/AedanBoi/Blobcraft)

## What it does

| Area | Summary |
|------|---------|
| Discord Social SDK | Loads Discord’s C Social SDK via **JNA** inside the Minecraft client JVM |
| Messaging | In-game DMs, popups, chat hub, pop-out panels, replies |
| Voice | Lobby voice calls with mute/deafen and a participant overlay |
| Rich presence | Discord activity for singleplayer / multiplayer (address shown only as typed) |
| Linked channels | Play in Discord channels that the mod developer has provisioned as Social SDK lobbies |
| Presence rooms | Optional Cloudflare Worker rooms so players on the same Minecraft server/sub-instance can discover each other and relay lobby invites |
| Guest auth | Optional provisional Discord accounts keyed to the Minecraft UUID (no Discord login) |

This mod does **not** add blocks, items, entities, or dedicated-server gameplay logic. Almost everything is client-only.

## Requirements

- Minecraft **26.2**
- Fabric Loader **0.19.3+**
- Fabric API
- Java **25**
- A Discord application with Social SDK access and **Public Client** (PKCE) enabled

## Builds

The Gradle project produces two JARs (bot / unlock tooling is compile-excluded from public):

```bash
./gradlew buildBoth
# → build/libs/blobcraft-*-public.jar
# → build/libs/blobcraft-*-dev.jar
```

| Artifact | Audience |
|----------|----------|
| `public` | Players — no bot credentials code, no Unlock Channels UI |
| `dev` | Maintainer tooling only |

See [docs/builds.html](docs/builds.html).

## Discord natives

Native Social SDK binaries are **not** stored in this Git repository (size). Place them under `src/client/resources/discordSDK/` as described in that folder’s README before building a runnable JAR.

## Presence Worker

A secret-free reference Worker lives in [`cloudflare-example/`](cloudflare-example/). Deploy your own instance and set `presenceWsUrl` in `config/blobcraft.json`. The bot token for guest auth is a **Wrangler secret**, never part of the Minecraft JAR.

## Security highlights

- Only the Discord **Application (Client) ID** is public in source. No Client Secret.
- OAuth tokens and bot credentials live under the local game directory / Wrangler secrets — gitignored.
- Public JAR physically excludes `discord/bot/**` and unlock UI.

Full policy: [docs/security.html](docs/security.html).

## License

[CC0-1.0](LICENSE) (project template license; Discord Social SDK remains under Discord’s terms).
