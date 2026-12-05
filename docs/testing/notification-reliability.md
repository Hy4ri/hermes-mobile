# Notification reliability acceptance

Local tests exercise state and routing contracts. They do not prove Android posted a card, the intended gateway sent an event, or a recipient received a cron delivery. No Agent changes or additional gateway API are required. Publishing the branch, installing the CI APK, and merging are separate gates.

## Device procedure

Use the CI APK built from the candidate commit on the authorized ALI_NX1. Record the APK commit, Android version, notification permission, channel importance and battery mode. Test both an in-place upgrade and a clean sign-in. Use two gateways and two active profiles; reuse a stored chat ID across different scopes. Compare each gateway receipt, cron snapshot, board event ID or request withdrawal with the Android notification tag, timestamp, shade recording and tap destination. Do not include credentials, request bodies or chat text in shared evidence.

| Case | Expected result |
| --- | --- |
| Two simultaneous replies and duplicated completion/receipt | One card per eligible turn. The first turn does not release the second turn's background demand. Seeing a reply dismisses only its matching card. |
| Accepted reply followed by process kill and reopen | For an unexpired admission on a supported receipt route, reconcile under the same sign-in. An already posted or ambiguous delivery must not sound again. Record unsupported routes separately. |
| Background, screen off, Doze, task removal and force-stop | Record each separately. Android may defer or stop execution. No real-time delivery promise after force-stop or with no running process. |
| Gateway/profile switch, logout, replaced token and stale taps | No cross-owner navigation, alerts or actions. Verify the old notification cannot submit to the new socket. |
| Cron re-enable, reconnect and reader handoff | First successful snapshot baselines silently. Same run never alerts twice. Two intervening runs may expose only one. Verify known failure and delivery-failure outcomes and correct gateway/profile tap. |
| Kanban first subscription and reconnect | No pre-baseline backlog. An event after the snapshot head is eligible. Same job/task ID on a different board or gateway does not replace the first card. |
| Approval withdraw/expire and stale notification action | A closed or disconnected request cannot be answered by the old action, and no approval is reconstructed from Room. |
| App permission denied or alerts channel disabled | No card appears. Settings reports the available Android state. Test restoring permission without reopening a stale action. |

## Measurements (not yet run)

Measure gateway commit to notification shade for at least 20 trials per tested socket-woken source. Record p95 against the 5-second target, the miss count, and any late or suppressed events separately. Compare Android's post timestamp with the shade frame. Measure receipt catch-up separately, and inactive cron catch-up against the next successful refresh (60 seconds nominal, with jitter and backoff, not a deadline). Record idle calls per minute before and after the change with one and two configured gateways. Do not infer performance from JVM tests.

## Expected source limits

- Cron reports the latest observed run per job, not run history or delivery outcomes the gateway does not expose. Inactive SSH routes and inactive named server profiles do not get a cron or reply read via a default-profile fallback.
- Kanban monitors at most 12 active boards on the selected gateway using the existing background connection. Upgrading discards the old endpoint-only alert cursor because it cannot prove the account or active profile. The first authorized board snapshot after upgrade establishes a fresh head. Older gateways that omit the head cannot be monitored for catch-up.
- Receipt recovery starts only after the app has durably stored a correlated, accepted admission and applies within the 30-minute local recovery window. Receipt authorization and backend availability may still prevent recovery. Foreground-service starts remain subject to Android policy.
- A claimed row with an absent card is ambiguous. Do not post it again, since it might have been dismissed. Android posting and the local database cannot commit as one transaction.
