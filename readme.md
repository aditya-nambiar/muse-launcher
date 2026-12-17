# Muse Home · Eclipse

An experimental Android home screen built on [Kvaesitso](https://github.com/MM2-0/Kvaesitso). Eclipse runs on Android 11 and newer. The Android 8–10 fallback is Kvaesitso's original home screen. This is an independent project.

**Integration status** — The briefing and decision card use local demo data. Approve and Dismiss clear the example on this device. They never send messages, modify a calendar, or authorize an action. Live pairing, push updates, and the agent's decision queue are pending. Consequential actions require approval in Muse.

## Install on a Galaxy phone

1. Open the signed Eclipse test APK on the phone using **My Files → Downloads**. If asked, allow installation for that source only, then revoke that permission after installing.
2. Open **Muse Home · Eclipse**. You can try it before changing your default. The home screen works without enabling accessibility or notification access.
3. Hold the clock to open **Edit home**. Pick favorites and groups, add Space links, select the Muse app, or switch off the demo.
4. When ready, choose **Settings → Apps → Choose default apps → Home app → Muse Home · Eclipse**. To switch back, select **One UI Home** in the same menu.

## Controls

- Tap **All apps** or swipe up starting on **Collections**. The bottom edge stays free for system gestures and Samsung Wallet. Verify Wallet Quick Access on your own device.
- **Search or ask** opens local app search. **Ask Muse** lets you explicitly copy a question and open the selected app to paste it. Selecting an app never sends the question.
- Pin up to five apps and five HTTPS links to Spaces. Android supplies installed app icons. Hold a group to edit its name, apps, or icon. Search the 72 group icons by name or keyword.
- Hold the Muse button to choose an installed app and, if it exposes a suitable call shortcut, select it. **More** in the drawer opens Kvaesitso search.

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

The Robolectric tests use Android 14 at 390 × 844 dp. They exercise app discovery, search modes, gesture handling, favorites, group editing, and local demo actions. They do not exercise the Samsung Wallet overlay or a live Muse account.

## Credits

See the [original Kvaesitso documentation](KVAESITSO.md) for upstream details. This fork retains the [GPL license](LICENSE.txt). The bundled [DM Sans font](app/ui/src/main/assets/DM-Sans-OFL.txt) and [Lucide icons](app/ui/src/main/assets/Lucide-license.txt) have separate licenses.
