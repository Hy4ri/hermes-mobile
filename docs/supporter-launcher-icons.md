# Supporter Pack launcher icons (#1057)

All builds expose **Settings > Appearance > App icon**. Default is unchanged artwork; Glacier, Dusk and Ember keep the winged H in the adaptive safe zone. Android themed icons use the same monochrome mark for all four choices, so the palettes are only visible with launcher theming disabled. The picker uses the device's adaptive icon mask; another launcher may use a different mask.

Choose a preview and press **Apply icon** to commit. **Restore default** returns to the default icon. The active choice is read from PackageManager, not an app preference; Android owns persistence across process restarts and same-package updates, so alias names must remain stable. Android 13+ changes all aliases together; on older releases the new one is enabled first. MainActivity stays enabled as the target for notifications, widgets and explicit shortcut intents. The active alias owns the two free static actions and receives published session shortcuts.

## Release builds

The four alias declarations live in the main manifest, so every distribution (GitHub, F-Droid, Play) registers them and the picker is available to everyone with no entitlement gate. `MainActivity` itself carries no LAUNCHER intent-filter; the enabled alias owns it. Local device icon choice is not a purchased item to restore across devices.

Verify on a release build (for example the CI release candidate) on a device:

| Scenario | Expected |
| --- | --- |
| Clean installation on Launcher3 and the supported OEM launcher | One default app entry; free New Chat and History work. |
| Select each alternate, return to the launcher, reopen from the drawer | Launcher shows the applied icon after refresh; long-press actions and published session shortcuts are still available. |
| Switch on Android 26–32 and Android 33+; force-stop/restart; update in place with the same signing key | Exactly one entry is enabled and the applied choice persists. MainActivity still opens from notifications, shortcuts and widgets. |
| Upgrade from an older build with its app icon on the home screen, then switch the icon | Check the old placement and pinned shortcuts; launchers may remove the app placement when its component changes. Do not promise the launcher will keep it. |
| Reinstall and relaunch | Default icon active again; switching works without any purchase or sign-in to a store account. |

`LauncherIconDeviceTest` checks the registered icon, stable activity target and the two free actions on an emulator. `LauncherIconPickerTest` exercises preview vs. apply and the reset-to-default path. Neither test asserts home-screen placement or OEM cache behavior.
