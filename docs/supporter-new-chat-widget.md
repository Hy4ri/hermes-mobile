# New chat widget prototype (#1053)

Add **New chat** from the Android launcher in an integration debug build. Pick a visible Hermes profile on your current connection. Each widget gets its own selection. Tap once to open fresh chat on that profile; Hermes asks before replacing unsent work in the destination composer. Profile names stay off the launcher. To switch a widget’s target, use the launcher’s reconfigure control where available.

The widget never switches connections for you. If you move to another connection, switch back in Hermes or reconfigure the widget. A live profile check distinguishes a deleted or hidden profile from an unreachable gateway. A successful check that no longer includes the target invalidates the binding and offers a new selection. Failed checks do not fall back to the active profile. If you’re signed out, sign in to the original connection and tap again. Restored launcher slots require a new selection. Either privacy lock disables widget actions that would read the profile roster or start chat.

## Release gate

The receiver, configuration activity and tap route are registered in the main manifest, so the widget ships in every build (GitHub, F-Droid, Play) with no entitlement gate. Locked or signed-out states open an explanation and never start chat.

[Layout preview: light, dark, and 150% text](screenshots/supporter-new-chat-widget-preview.png). The preview does not exercise launcher behavior.

## Launcher acceptance on the integration CI APK

| Check | Expected |
| --- | --- |
| Add two widgets for different profiles on the same connection | Each opens its own profile with one tap, warm or cold. No name appears on the launcher. |
| Create unsent work in the target profile, then tap the widget | No draft is discarded without confirmation. |
| Delete or hide one target, then tap that widget | Offer a new profile; never create a chat on the other widget’s profile. |
| Disconnect temporarily, then tap and retry | Show a recoverable failure and keep the existing binding. |
| Sign out and tap, or switch to a different connection | Offer sign-in or reconfiguration; do not launch on an unintended connection. |
| Restore launcher layout, cancel setup, or remove one instance | No restored binding; cancellation/removal does not affect the other widget. |
| Enable App Lock or Profile Lock | No profile picker data or chat routing through the widget. |
| Restore first-time purchase on a test device; test pending/refunded access | After #1052: only verified access launches, and the recovery action reaches the real restore UI. |
| Use the normal launcher shortcuts, including in release | Existing New chat and History shortcuts stay free. |
