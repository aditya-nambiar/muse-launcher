# Muse Home · Eclipse

An experimental Android home screen built on [Kvaesitso](https://github.com/MM2-0/Kvaesitso). Eclipse runs on Android 11 and newer. The Android 8–10 fallback is Kvaesitso's original home screen. This is an independent project.

**Integration status** — Eclipse detects the personal Muse app and checks for its installed voice, chat, and text sharing activities. For a briefing, choose a Muse Space dashboard or the Muse Feed widget. The provider controls its contents and tap behavior. A Space is a snapshot that opens in Muse. There is no launcher polling or sample briefing. The private agent queue, pairing, and FCM delivery are not connected. Consequential actions require approval inside Muse.

## Install on a Galaxy phone

1. Open the signed Eclipse test APK on the phone using **My Files → Downloads**. If asked, allow installation for that source only, then revoke that permission after installing.
2. Open **Muse Home · Eclipse**. You can try it before changing your default. The home screen works without enabling accessibility or notification access.
3. Hold the clock to open **Edit home**. Pick favorites and groups, add Space links, or change the briefing widget.
4. Tap **Set as Home**, select **Muse Home · Eclipse**, and confirm. Alternatively choose **Settings → Apps → Choose default apps → Home app → Muse Home · Eclipse**. To switch back, select **One UI Home** in the same menu.

## Controls

- Tap **All apps** or swipe up starting on **Collections**. The bottom edge stays free for system gestures and Samsung Wallet. Verify Wallet Quick Access on your own device.
- **Search or ask** opens local app search. **Ask Muse** lets you share text explicitly when Muse advertises a text receiver. If sharing is unavailable, the fallback explicitly copies your question and opens the selected app for pasting. Local search never shares text.
- Pin up to five apps and five Spaces, mixing HTTPS links and Muse widgets. Android supplies installed app icons. Hold a group to edit its name, apps, or icon. Search the 72 group icons by name or keyword.
- Tap **Call Muse** to request the voice action. Hold the button to review shortcuts. If voice is unavailable, the button reads **Muse**. **More** in the drawer opens Kvaesitso search.

## Switch among Muse Spaces

Hold the clock and choose **Favorite Spaces**. Use **Pin current Space** to keep an existing Space snapshot, or **Add from Muse** to choose another. Type a short label for Home, approve the widget in Android and select the matching Space in Muse. Cancelling the picker leaves existing favorites unchanged.

Tap a label to display that Space. Tap the snapshot to open it in Muse. If you have also configured a separate briefing widget, tap the active label again to return to it. Hold a label to rename or unpin it. Removing a pin only removes that local widget.

## Build the Kvaesitso fork

Use JDK 21, Android SDK platform 37.2, and build tools 37.0.0. Configure the SDK using ANDROID_HOME or local.properties. Run these commands from the repository root.

```sh
./gradlew :app:app:assembleDefaultDebug
adb install -r app/app/build/outputs/apk/default/debug/app-default-debug.apk
```

The test package is `de.mm20.launcher2.muse`. Updates require the same signing key. A build made with another developer's debug key cannot update an existing installation in place. Keep your signing material private.

## Test the shared home screen

The small preview project reuses the Kotlin files in [app/ui](app/ui/src/main/java/dev/muse/home) and the same assets. It uses SDK platform 36.1. Its independent package, `dev.muse.home`, has separate preferences and omits the Kvaesitso services.

```sh
./gradlew -p muse-preview :app:testDebugUnitTest
./gradlew -p muse-preview :app:assembleDebug
```

The Robolectric tests use Android 14 at 390 × 844 dp. They exercise app discovery, search modes, gesture handling, favorites, group editing, and the disconnected state. They do not exercise the Samsung Wallet overlay or a live Muse account.

## Credits

See the [original Kvaesitso documentation](KVAESITSO.md) for upstream details. This fork retains the [GPL license](LICENSE.txt). The bundled [DM Sans font](app/ui/src/main/assets/DM-Sans-OFL.txt) and [Lucide icons](app/ui/src/main/assets/Lucide-license.txt) have separate licenses.

## Emulator smoke test

On a dedicated English Android 14 Google APIs emulator, install the fork and select Eclipse as Home. Run the following command with the emulator serial from `adb devices`.

```sh
python3 muse-preview/tests/emulator.py emulator-5582
```

This checks system Home, All apps, Back, swipe, search, explicit mode selection, launching Android Settings, and returning Home. It does not call Muse or send text.
