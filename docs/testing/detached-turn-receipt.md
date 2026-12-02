# Detached-turn receipt contract (#1923)

Run from Hermes Mobile with a Hermes Agent checkout and its Python 3.11+ test environment:

    scripts/verify-detached-turn-receipt.sh ~/Projects/hermes-agent

The default revision is the upstream commit this probe was written against. Pass a second argument to test another upstream revision. Set HERMES_PYTHON to an absolute interpreter path if the environment is not at .venv/bin/python. The probe archives the revision into scratch space, starts two real gateway owners with separate homes and sign-ins, and uses loopback-only model fixtures. It never loads real Hermes credentials or sends a real model request.

## What the probe proves

A starts a phone-shaped turn through the password sign-in, cookie, dashboard WS-ticket and /api/ws path. The fixture holds the model response until after A's original socket closes. A fresh A socket uses the existing cookie to mint a new ticket and reads only prompt.receipt, with the session and admission IDs from the original acknowledgment. B refuses A's receipt and can complete its own chat while A is held. The A watcher sees started and then terminal/completed for the exact admission, with one model call on each owner. It never invokes session.resume or submits from the watcher.

This is backend verification, not an Android lifecycle, push-notification, or device test. It covers a single served agent per gateway, not named-profile routing or legacy gateways.

## Android implementation constraints

- Use the canonical session authority's acknowledged admission ID. Legacy acknowledgments without an admission cannot be watched safely; do not infer a completion from is_active, transcript text, or a mutation revision.
- Pin the saved connection and agent before disconnect. Mint a ticket from that scope only, using the same isolated credentials model as the cron slice. Do not point the active REST or WS singleton at the old gateway, and never call session.resume as part of a watch.
- Keep the watch bounded and cancel it on return to the source, auth revocation, endpoint/profile changes or timeout. The watcher only reads the receipt. A terminal failure is not a successful reply; an unknown or unsupported receipt is not a completion.
- Deduplicate the primary event and the watcher by admission. A detached alert must select its recorded gateway and agent before opening the stored chat, and must not expose inline reply against the selected singleton.
- Verify on Android with two independently configured gateways: start A, switch to B while A is blocked, complete a B turn, release A, and verify exactly one A-labeled alert whose tap opens A's chat. Also verify the existing selected-gateway reply flow with no switch.

## Android verification

Enable **Settings → Behavior → Notify when a session completes**. Use two signed-in, independently configured gateways on a build with the session-authority protocol. The watch is in-memory only and covers the default agent on a directly reachable gateway. It expires after 30 minutes, stops reading if you return to the source gateway, and does not fetch the response body. Legacy gateways, named agents, and inactive SSH tunnels are not watched.

1. On A, start a reply that takes more than a few seconds. Switch to B after A has accepted the message.
2. Complete a reply on B. Leave B selected until A finishes.
3. Verify exactly one A-labeled notification, with no inline reply button. Tapping it must switch to A and reopen A's original conversation.
4. Repeat with the app backgrounded on B. Then repeat while switching back to A before its reply lands: A's existing chat behavior should take over without a second notification. Verify that turning off session-completion alerts suppresses the detached alert.
