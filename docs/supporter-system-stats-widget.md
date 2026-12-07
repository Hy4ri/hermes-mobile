# System Stats widget prototype

Add **System stats** from the Android launcher in a debug build. All instances follow the app’s selected Hermes connection. The refresh button requests one shared sample; Android also requests periodic updates on a best-effort 30-minute schedule. The widget does not keep a connection open or wake the app just to expire a sample.

The widget reads `GET /api/system/stats` through the authenticated, connection-scoped HTTP client. It shows the host-reported CPU, memory and disk usage percentages. Disk usage refers to the filesystem containing Hermes home. Each metric is optional: a dash means it was not reported, while `0%` is a real reading. A missing endpoint or a response with no reported percentages shows an unsupported state.

If a refresh cannot reach the host, the widget keeps the last sample for that connection in memory and shows an offline timestamp. Temporary HTTP errors keep the sample but label it stale instead of claiming the host is offline. After 30 minutes it marks even a successful sample stale when the app can redraw. The date and time are always shown for a sample because a launcher may retain its last rendered card after the app process stops. Authentication failures, connection changes, supporter-access loss and privacy locks clear the displayed sample rather than reusing it. None of the readings is stored on disk by the app.

## Launcher acceptance

1. Add the widget, compare CPU/RAM/disk against `/api/system/stats`, and check that manual refresh advances the sampling time. Place two instances and confirm they follow the same selection.
2. Take the current host offline and refresh. Expect the previous readings with an offline timestamp. Switch to another host and confirm no readings from the previous host remain. Refresh against a host without the endpoint or without one of the metrics and confirm it never substitutes a zero.
3. Turn on either privacy lock or sign out and confirm values are hidden. Inspect sizing on the target launcher, including large text. The debug preview is not a substitute for this check.

## Release gate

The provider is registered only in the debug manifest. A missing billing source enables the prototype only in that build; when installed, the shared Supporter Pack source controls access. Keep release registration off until #1052 is wired and purchase, restore and revocation are verified on a Play test account.
