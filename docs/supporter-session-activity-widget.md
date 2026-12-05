# Session Activity widget prototype

Add **Session activity** from the Android launcher in a debug build, then choose a visible Hermes profile on the current connection. Each widget keeps its own selection. Its **Profile** button changes that selection. Tap the card to open Hermes and reconnect when needed. The widget never publishes profile names, session names, or transcript text, and hides its snapshot when either privacy lock is enabled.

## What the Gateway can tell us

| Display | Evidence |
| --- | --- |
| Running now | The canonical, profile-routed `session.list` inventory (`scope: "live"`). Count only explicit `running: true` rows. The live picker covers visible conversations, not hidden/archived sessions or internal jobs. Its 200-row limit has no live cursor, so a full page cannot produce an exact total. |
| Waiting | Unavailable. The profile-scoped live response exposes only `running`, not a waiting flag. The legacy roster reports `waiting` but may mix profiles. A started turn can remain in flight while blocked, so the running flag cannot separate it into a waiting count. |
| Finished today, Failed today | Unavailable. Neither session end reasons nor the replay of `message.complete` events is a complete daily outcome history. The app's History attention marks are not history either: they represent events this client heard and may clear on read. |

Legacy Gateways can return a process-wide `session.active_list` roster without profile ownership. `/api/sessions` also exposes a recency flag, not a running flag. Neither is used as a fallback. An older Gateway, unserved profile, invalid payload, or incomplete live page shows no count rather than zero.

The widget reuses the app's WebSocket and refreshes on connection or launcher update. The launcher typically requests an update no more often than every 30 minutes. Last successful snapshots are memory-only and carry an absolute update time. They become stale after a failed transport refresh or 30 minutes while the app can redraw the widget. Android may keep displaying the last timestamp after the process stops. No persistent background connection is opened just for this prototype.

## Release gate

The widget is not registered in release builds. Wire release access to the shared purchase and restore entitlement (#1052) and validate a supported Gateway before shipping. Populating Waiting requires an explicit profile-scoped waiting signal that distinguishes it from Running. Populating daily fields requires a profile-scoped, complete, timestamped outcome source and an explicit day/time-zone definition. Do not synthesize a daily total from partial events.

For launcher acceptance, place two widgets for different profiles and open Hermes with a supported Gateway. Run a turn in one profile and confirm only that widget's running total changes after refresh. Disconnect and check the stale timestamp, then enable a privacy lock or sign out and confirm counts disappear. Reconnect to a legacy Gateway and check that unknown counts remain dashes. Verify placement, resize, and reconfiguration on the target launcher; a layout preview does not cover those flows.
