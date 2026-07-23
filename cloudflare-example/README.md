# Blobcraft presence Worker (example)

Public, secret-free reference implementation of the presence / invite-signaling
service used by the Fabric client. Deploy your own copy; do not commit Wrangler
secrets or `.dev.vars`.

## Endpoints

| Path | Purpose |
|------|---------|
| `GET /health` | Liveness JSON |
| `GET /ws?...` | WebSocket presence room (requires Discord OAuth access token) |
| `POST /provisional-token` | Issues a Discord Social SDK provisional (guest) token via bot secret |

## Secrets

```bash
npx wrangler secret put DISCORD_BOT_TOKEN
```

The bot token must belong to the **same** Discord application as the mod Client ID.
It never ships inside the Minecraft JAR.

## Client config

Set `presenceWsUrl` in `config/blobcraft.json` to your deployed `wss://…` URL.
Leave it empty to disable presence.

See the [Presence docs](../docs/presence.html) for the full protocol.
