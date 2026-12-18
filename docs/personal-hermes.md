# Personal Hermes for Android

This build opens a single conversation with your own Hermes agent, and search stays inside that conversation. Tap the Hermes mark at the top to reach settings. The examples below use made-up data.

## Connect

1. Install the signed personal APK. Its package is `com.m57.hermescontrol.personal`, so it keeps its own data and can sit alongside Hermes Mobile.
2. Join your private network, choose **Connect to Hermes**, enter your dashboard URL and follow the gateway’s sign-in method. When you’re away from home, use HTTPS or an encrypted private tunnel you trust.
3. Allow notifications if you want replies and approval requests while a turn is running. Delivery depends on the private connection staying up, so Android can interrupt it if it stops the app or the VPN.
4. Send your first message. The app remembers the conversation for the selected gateway and agent profile, loads older history as you scroll back, and searches everything it has loaded, including the text inside interactive replies.
5. Use **+** for photos, the camera and files. Hold the microphone to record a voice note and release it to send; the gateway transcribes the note into text. Hermes still needs its own access to whatever apps or services you ask it to use.

## Keep separate bots

Hermes opens your last conversation. Tap the back arrow or swipe back to see **Bots**, with the most recent conversations first. A check marks the open bot. Tap a bot to open its chat, hold it to rename it on this phone, or pull down to refresh the list.

Tap **+** in the Bots list to create a bot. Each bot gets its own cat, and the default bot gets the winged Hermes cat. Enter a name and tap **Shuffle** to try another cat, and no two of your bots share one while a different cat is free. Your choice stays on this phone. An uploaded profile image takes precedence over the mascot. Each bot is a separate Hermes profile on your gateway with its own conversation, memory and skills. A new bot starts with the current bot’s model and keys and an empty chat. The app remembers each bot’s thread separately. Replies and approval requests reach you only for the selected bot.

## Let Hermes build a reply

Tap the Hermes mark, choose **Set up interactive replies** and then **Add to draft**. Read the instructions, then send them as an ordinary message in this conversation, and send them again if Hermes forgets the format. Nothing changes on the gateway. You can also put the [same instructions](../app/src/main/res/raw/phone_ui.txt) in your agent’s own configuration.

Try asking “Compare the two morning flights by price, show the stops in order, and let me choose one before we book.” Hermes can combine paragraphs, headings, facts, totals, timelines, bars, expandable details, single and multiple choices, editable fields and a button that opens its live screen. The app checks the JSON and draws it with native Android controls. A reply can hold up to six panels of up to sixteen blocks each, and anything it can’t read falls back to plain text.

```hermes-ui
{"title":"Friday in Delhi","blocks":[
  {"type":"event","time":"09:30","text":"Meet at arrivals"},
  {"type":"choice","label":"Transfer","options":["Metro","Taxi"]},
  {"type":"field","label":"Notes"}
]}
```

**Add to draft** puts your answers in the message box for you to review, and nothing is shared until you send it. Don’t type credentials into a generated field. Panels can’t run code or grant permissions, and only a real approval request from the gateway shows the approval buttons, alongside the actual command it wants to run. Approval policy, website access and what Hermes is allowed to do are all set on your server.

## Take over a website

1. You need a gateway running [Hermes Agent Screen](https://github.com/NousResearch/hermes-agent/blob/4ff69a6e0e445cd2d644103bd9c1cce5f5fb8ca0/apps/docs/content/en/user-guide/features/bot-screen.md) with a browser on its Linux desktop; `hermes computer-use screen status` on the host tells you whether it’s ready. The app can start an installed screen when you ask, but it never installs anything on the host.
2. Tap the activity line or the Hermes mark and choose **View Hermes’s screen**, or tap the screen button in a reply. The button always opens the connected profile’s own screen, since a reply can’t supply a URL or a viewer token.
3. Watch first, pinching to zoom and dragging to pan. When you’re ready, tap **Take over** and confirm, then check the address bar in the remote browser. The header above the stream names your gateway.
4. Tap a field on the remote screen and use the keyboard button to type, swipe at normal zoom to scroll, and use **Tab** to move between fields. Once you’ve signed in and cleared anything private, tap **Hand back to Hermes**. If Hermes is waiting on a question, answer it in the chat. Sites that insist on a passkey or this device’s biometrics won’t work, because the viewer can’t pass along your phone’s cookies or passkeys.

The viewer uses the gateway’s one-time display ticket, an authenticated WebSocket and a control lease for each viewer. It ignores the remote clipboard, blocks Android screenshots of the window and keeps what you type out of the chat and your drafts. If the connection drops, Hermes may stay paused until you reopen the viewer, and you should only reclaim control of a session that was yours.

Only sign in on a host you trust. The remote computer sees every keystroke and its browser keeps the session afterwards, and pausing Hermes doesn’t shield your typing from other software on that machine. The phone can’t confirm a site’s address from video, and handing control back doesn’t tell anyone whether the sign-in worked.

## Build and update

With the Android SDK and the JDK from the repository guide, run `./gradlew :app:assembleRelease -PpersonalBuild=true -PversionName=1.0-personal -PversionCode=1`. The APK it produces is unsigned, so sign it yourself with Android’s `apksigner`. Back up the signing key and its password somewhere outside the project, because every update needs the same key, the same application ID and a higher version code.

## Design

The app follows the “Sentence + Ink” direction chosen from the [HTML design study](../design/Hermes.html), and the [reference renders](../design/reference/) show each screen in light and dark. It’s set in [DM Sans](https://fonts.google.com/specimen/DM+Sans) under the SIL Open Font License, and the Hermes mark is drawn in code.
