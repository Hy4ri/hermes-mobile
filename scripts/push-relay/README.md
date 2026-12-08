# Self-Hosted UnifiedPush Relay for Hermes Mobile

A zero-dependency Python 3 bridge that connects the official Hermes Agent
[`hermes-mobile-app-connector`](https://github.com/NousResearch/hermes-official-plugins/tree/main/hermes-mobile-app-connector)
plugin to Android **UnifiedPush** distributors (such as **ntfy**, **NextPush**,
or **Sunup**) with no Google Play Services or Firebase dependency.

## Why UnifiedPush + Self-Hosted Relay

- **No Google dependency in F-Droid builds**: `com.m57.hermescontrol` stays
  100% F-Droid compatible.
- **No reliance on closed third-party relays**: Nous's hosted push relay is not
  open for third-party Android package enrollment, while
  `hermes-mobile-app-connector` accepts any HTTPS `relay_url` (or
  `http://127.0.0.1` for local testing) that implements `POST /notify` with
  `Authorization: Bearer <install_key>`.
- **End-to-end encrypted previews**: The relay never sees `preview_key` and
  forwards the AES-256-GCM sealed preview envelope verbatim. Only
  `SHA-256(install_key)` is stored on disk (`0600`).

## Quick Start

```bash
python3 scripts/push-relay/relay.py --host 127.0.0.1 --port 8787
```

Expose it behind HTTPS (Caddy, Nginx, or a Cloudflare Tunnel) so
`hermes-mobile-app-connector` accepts the URL (for example
`https://push.example.com`). For local testing on the same host as Hermes,
`http://127.0.0.1:8787` is also accepted by the plugin.

In Hermes Mobile:
1. Install a UnifiedPush distributor (for example **ntfy** from F-Droid).
2. Open **Settings -> Notifications -> Push Relay Connector**.
3. Enter your relay URL and tap **Pair profile**.

## Endpoints

- `GET /health` -> `{"ok": true}`
- `POST /register` (`Authorization: Bearer <install_key>`) -> registers a
  device's UnifiedPush endpoint (`{"endpoint": "...", "device_id": "..."}`)
- `DELETE /register` (`Authorization: Bearer <install_key>`) -> unregisters a
  device (`{"device_id": "..."}`)
- `POST /notify` (`Authorization: Bearer <install_key>`) -> forwards the raw
  connector JSON envelope to all registered UnifiedPush endpoints for that
  `install_id`

## Delivery Limits & Fallback Behavior

Push delivery on Android is best-effort, not unconditional:

- **Android Force Stop**: Force-stopping Hermes Mobile (or its UnifiedPush
  distributor) halts background delivery until the user manually reopens the
  app.
- **OEM Battery Killers**: Aggressive background restrictions on the
  UnifiedPush distributor can delay or drop wakes unless the distributor is
  exempted from battery optimization.
- **Cross-transport deduplication**: When both WebSocket and push are active,
  Hermes Mobile reconciles the durable server `messages.id` over authenticated
  REST and routes through `NotificationDeliveryCoordinator` so each reply
  alerts once. If the gateway is unreachable (for example off-LAN), push falls
  back to deduplicating by the connector's HMAC `event_id`.
- **Fallback**: Older Hermes servers without `hermes-mobile-app-connector`,
  unpaired profiles, and devices without a UnifiedPush distributor keep the
  existing WebSocket and background notification behavior unchanged.
