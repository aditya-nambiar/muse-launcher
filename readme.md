# Muse Home · Eclipse

An experimental Android home screen built on [Kvaesitso](https://github.com/MM2-0/Kvaesitso). Eclipse runs on Android 11 and newer. The Android 8–10 fallback is Kvaesitso's original home screen. This is an independent project.

Eclipse uses the installed Muse app directly. No extra server, account pairing or launcher polling is required. Muse supplies the dashboard snapshot, Space destinations and optional Ask Bar. All decisions stay in Muse.

## Eclipse v23 · Home recovery

Returning to Home reuses the current layout when it is healthy. Eclipse checks for missing or collapsed content on return and focus. There is no background timer.

If Android delivers a missing or invalid widget view, **Widget unavailable · Settings** opens the relevant setup screen. The next valid update restores the widget automatically. A card showing only **As of** is a rendered snapshot. Tap **⋯ → Reload** in the widget to request another snapshot from Muse.

## Eclipse v21 · Swipe through Spaces

Swipe horizontally on the Space briefing. Swipe left for **Pending decisions** and right for **Health Dashboard** when that favorite widget is present. With three pages, swipes wrap around. The small marks below the widget show the current page. The **⋯** button inside the widget is Muse’s own menu. Tap **Reload** there for a fresh snapshot.

The default decisions page is a shortcut. Choose **Open Muse Dash → Muse dashboard → Needs You**, then **Dismiss** or **Snooze** on the relevant card. The Tasks tab is separate. Swiping never modifies tasks or grants approvals. Muse does not provide a separate live view of this column to Eclipse.

Long-press the clock, then choose **Home widget → Swipe left** or **Swipe right** to assign a favorite Space widget. Eclipse reuses the existing binding and loads each side only when first shown. Opening Home starts at the briefing. Notification redraws preserve the selected page.

## Space briefing

Hold the clock and select **Home widget → Space briefing**. Choose the private briefing Space in Muse’s picker. Android may ask to bind the widget. Cancel to keep the current layout. This uses a separate widget slot and leaves all five favorite Spaces available.

Muse supplies the entire snapshot and controls its refresh. Tapping the snapshot opens its Space. Eclipse cannot read the contents or decide whether a rendered image is stale. Include a visible generation time in the Space itself. No launcher polling, notification access, server, or additional account is required for this view. The weather shortcut remains beside the clock. The private Eclipse Space leaves weather to that shortcut.

Changing this setting leaves existing Muse schedules and alerts alone. To compare, select **Home widget → Compare notification briefing → View latest update** if you receive tagged Muse messages. They cannot cover the Space. Check for a newer timestamp on Home after a scheduled run with Muse closed before stopping the old task in Muse. Keep native approvals enabled. Select **Home widget → Restore previous layout** to release only the dedicated binding. If the widget provider disappears, tap **Reconnect Space briefing** on Home to reselect or restore.

## Home widget

Tap the time or date to open Clock. Hold either to open **Edit home**, also available as **Edit Eclipse Home** at the top of launcher settings. **Home widget** shows the current selection. When Feed is active, tap **Remove Muse Feed** directly in the editor. This removes the widget from Eclipse and leaves the Feed in Muse untouched.

With the Home widget **Off**, pinned Spaces remain shortcuts. A Space without a working shortcut opens its snapshot separately. To put a snapshot back on Home, select **Home widget → Favorite Space preview** or choose **Muse Space**. The Ask Bar, Muse updates and Catch up are independent of this setting.

## Attention filter

Hold the clock, open **Notifications**, turn on **Essentials**, then choose **Attention filter → Turn on filter**. The filter is opt-in. Turning it off keeps Essentials active. To see the original notifications that apps still have posted, turn off Essentials.

- **Pass** posts a private, generic Eclipse alert for urgent items. Android keeps the source notification hidden. The alert opens Home. Silent channels stay silent, multiple priority items share one alert, and the phone or a connected watch may suppress sound. No replies or approvals are performed.
- **Summary** groups by conversation or source app and selects representative sentences on Home. Tap **Catch up** to see individual notifications from up to three highlighted groups over Home. **Open notification** uses the posting app’s current, immutable activity link when available. The app controls the destination and may restore a previously open screen. A missing or expired link never falls back to an unrelated app launch. **Hide** hides that item in the current session. Exact priority display names can be configured for direct chats. Display names do not authenticate anyone.
- **Discard** omits likely noise from Eclipse without cancelling the original. Closing a notification in another app also removes its highlight. Android can withdraw notifications before the launcher sees them.

The scope is personal-profile notifications intercepted by Essentials. The filter skips system services, secret and ongoing notifications, muted WhatsApp channels, calls, alarms, group summaries, work profiles, Eclipse itself and Muse (handled separately below). Redacted placeholders and detected verification codes stay out of Highlights and Pending. Detection is imperfect. Personal text may appear on unlocked Home. The filter keeps up to 64 visible queue entries in memory and reads up to six recent chat snippets per item. The separate tagged Muse snapshot has its own cache.

### Hosted Jev on a personal debug build

Local filtering is the default. Install the locally built APK and enable notification access. Run `python3 muse-preview/tools/provision_jev.py -d < /path/to/private-key-file` from the repository root with a TypeSafe API token in that file. Keep the file outside Git. The tool checks the APK, encrypts the token to a device-generated key and writes ciphertext to private no-backup storage. Choose **Notifications → Attention filter → Use hosted Jev**. The settings page shows decisions and fallbacks for this listener session. **Switch to local only** stops future calls. To remove the saved credential afterward run `adb -d shell run-as de.mm20.launcher2.muse rm -f no_backup/jev.token` and revoke the token at TypeSafe if needed.

- TypeSafe receives the source kind and up to 380 characters of the newest eligible body for classification with `jev-1.14.0`. Each item is a separate billable request. No title, package or sender fields are sent, though bodies may contain identifying information. WhatsApp, Telegram, work profiles, selected work apps, Muse and detected sensitive items are excluded. Personal-profile apps can still contain work data. Use the bypass list to exclude additional apps.
- The first queued alert schedules one non-waking alarm for about 30 minutes later. Android can defer it, especially during sleep. An overdue batch can also run when Home regains focus. Batches allow two requests at a time. Empty queues have no timer. Updated items replace earlier versions, and withdrawn items drop out. The small clock icon to the right of the time opens **Pending**. It appears only while items are waiting. **Process now** sends the batch early. A Jev-only urgent decision can be delayed until processing. Critical matches, priority contacts and saved choices take effect locally.
- Up to 64 pending items stay in memory. Overflow, errors, timeouts and previously posted alerts restored after reconnect use local classification. Switching modes can rebuild the list locally. Eclipse stores no notification bodies for training.
- Tap the sliders in **Pending** or **Catch up** to teach **Interrupt**, **Catch up** or **Hide**. **Review hidden** in filter settings covers up to 20 active hidden alerts. Choices match app, title and wording with normalized numbers. Up to 256 hashed rules are saved locally. This does not train Jev. **Forget this choice** and **Reset learned choices** remove rules.

Hold the clock and select **App icons** to switch between muted lavender and original colours. The launcher uses monochrome art where available, tints other icons and preserves work badges. Widgets control their own appearance.

The bundled model is a small three-class multinomial logistic regression on English words and word pairs, with conservative thresholds, local overrides and a fallback to Summary. Regenerate the weights with `python3 muse-preview/tools/train_attention.py`. The 178 examples are synthetic. The model can miss urgent items or promote noise, especially outside English. It is not a safety system. The digest selects original text using local sentence ranking. No Mac, hosted model, Tailscale connection or AICore download is needed.

## Apps that bypass the filter

Hold the Home clock, then choose **Notifications → Manage bypass apps**. On Samsung, open **App notifications → Add apps**, select the apps you want and tap **Done**. Remove an app from the list to return future alerts to the filter. Keep Eclipse allowed for Muse reviews and priority alerts. Samsung shares these exceptions across Do Not Disturb modes.

Android displays allowed notifications directly, preserving the original app’s channel and conversation settings. Muted chats and blocked notifications remain muted or blocked. Eclipse uses Android’s current interruption ranking and removes newly allowed items from Catch up. The user controls Android bypasses. The hosted classifier also enforces separate exclusions.

## Essentials

On Android 15 or newer, hold the clock and open **Notifications**. Enable Muse updates, Do Not Disturb access and review alerts, then choose **Turn on Essentials**. The app creates its own priority mode. Calls from anyone, alarms, media playback and existing Android priority channels are allowed. Review the phone’s Do Not Disturb exceptions separately. Emergency and system alerts follow device rules. Other modes may impose additional restrictions.

Android hides filtered notifications from the shade, lock screen, pop-ups, badges and status bar. Choose **Turn off Essentials** to reveal still-active notifications. Apps can withdraw or expire their own alerts. Eclipse keeps no notification archive and never cancels another app’s notification. Samsung can remove the mode during package replacement. Eclipse checks once after an upgrade to restore a missing opted-in rule. Check the switch after updating.

While Essentials is active, the personal Muse app’s **Needs your action** channel can generate a single generic **Review in Muse** alert through Eclipse. It opens a Muse-provided activity or the app. The channel is a routing hint. Delivery and the presence of an actual approval are up to Muse. Suggestions, chats and routine task updates do not generate this alert. Eclipse does not send other apps’ notification data to Muse. The separate attention filter above can prioritize phone-only notifications.

## Distracting apps

Hold the Home clock and choose **Distracting apps** in **Edit home**. X, Chrome and YouTube start selected. A launch requires two fresh questions combining addition and subtraction. Cancelling gives no unlock, and there is no grace period. Choose **Edit distracting apps**, change the selection and tap **Save changes**. Solve three questions with parentheses and two-digit multiplication to save the new selection.

The list uses package names, so aliases and work copies share the same rule. Regular collections and favorites are independent. The challenge applies to Eclipse app launches. Android Recents, other apps, external links, system notifications and third-party widget actions can start apps outside Eclipse. No accessibility service or device monitoring is used.

## Weather

Eclipse v22 keeps one weather shortcut at the top left beside the clock, including when the briefing is quiet or a Muse Space is active. Tap the symbol to open Samsung Weather or the Android weather app. The temperature under the symbol comes from the existing E7 briefing. If the reading is missing or over two hours old, only the shortcut appears. Eclipse makes no forecast requests and does not check location for this feature.

## Optional notification briefings

Long-press the clock and choose **Muse updates → Notification access → Eclipse · Muse updates**. Android grants access across apps. This service immediately filters by personal profile and Muse package, independent of the optional general Kvaesitso listener. No accessibility permission is needed. Disable the same switch to disconnect. Returning Home with access off clears this cache.

Choose **Home widget → Compact dashboard** and select a Space to put fresh briefings on Home. A separate **Dashboard** link next to **All spaces** opens that Space. Received summaries show up to two lines with their generation time. Routine text disappears at local midnight. A quiet check-in clears the old card. Alerts, linked actions and decision questions ending in a question mark trigger the Needs you view. These can also appear without a compact dashboard unless Space briefing is selected.

In **Muse updates**, check the latest timestamp, restore a hidden briefing or use **Check active notifications** to re-read still-posted Muse notifications on demand. If Muse posted in chat without an Android notification, copy the entire E7 line through END and choose **Recover from chat**. Paste and confirm to import it. Eclipse labels manual entries, rejects stale or incomplete copies and replaces them on the next newer delivery. It never reads the clipboard automatically. Tap the header to see the whole snapshot, restore hidden decisions or hide this update. Swipe horizontally or tap the counter to cycle through actions. **Later** hides one on this device until the next snapshot. **Open Muse Dash** launches the selected, pinned personal Muse Dash Space. Choose the indicated **Muse dashboard** or **Tasks** tab and look for the displayed title. The shortcut opens the Space only. The item reference is visible in details for follow-up with Muse. Eclipse never launches the briefing notification or resumes an arbitrary Muse screen for a line with no destination. Native approval alerts remain separate. A tap never sends a reply, approves a request, or executes text from a notification.

### Publishing from Muse

Create a dedicated side chat such as **Muse Briefings**. Set it as the sole destination for the existing hourly task. Keep its Android notifications enabled for delivery. Eclipse checks the sender and channel, so moving the job requires no launcher reconfiguration. Example instructions follow.

> Run on the hour from 6 AM through 11 PM daily in America/Los_Angeles. Leave midnight to 6 AM quiet. Publish one current, complete, plain ASCII line in this side chat with no surrounding commentary. Limit it to 90 characters total. Begin with E7, a space and the actual UTC generation minute in yyyyMMddHHmm. Optionally follow the timestamp with a space and F immediately followed by the current whole Fahrenheit temperature, such as F63 or F-4. Use a fresh observation from the configured city. Omit it when unavailable or when a priority item needs the space. Add space-separated fields and finish with a space and END. Use verified work completed, calendar events or useful changes, even if no urgent action is required. BRIEFING is the headline and TODAY is the next event or time. Prioritize ALERT for urgent changes and DECISION for a still-open question ending in a question mark. Use a colon and space after each field label. For a verified open item visible in Muse Dash, use ACTION with the board, stable ID and recognizable title as described below. Keep unlinked information descriptive. Drop stale or handled items. If nothing is useful, use BRIEFING: Quiet. Do not invent facts or include sensitive or test data. No other actions.

The schedule runs in Muse. An hourly scheduler can run overnight with an explicit instruction to exit before reading data or publishing outside the window. Eclipse has no periodic briefing fetch. Each publication can create a Muse chat entry and a notification. The filter keeps normal Muse chat alerts quiet while Essentials is active. Only the latest snapshot is retained.

Example of the format with a fictional timestamp and data

```text
E7 202612181500 ALERT: Leave by 8:25am DECISION: Move the 9am meeting? END
```

For a tracked item visible under **Muse dashboard**, use `ACTION: D/id Title`. For a task on **Tasks**, use `ACTION: T/id Title`. Use the same stable reference for that item across runs, with 1–32 ASCII letters, digits, underscores or hyphens. Use only verified records and never invent references. Repeat ACTION for distinct items within the 90-character budget. For example

```text
E7 202612181500 BRIEFING: Inbox sorted ACTION: D/q23 Review repair quote END
```

A reference cannot execute a command, navigate to an arbitrary URL or select an app. If the chosen shortcut is missing or its ID does not identify a Muse Dash Space, details show the tab and setup guidance. Unlinked decisions show **Details**. Never represent native approvals as dashboard actions.

Supported labels are `ACTION:`, `BRIEFING:`, `TODAY:`, `DECISION:`, `ALERT:` and `COMPLETED:`. Repeat DECISION for multiple choices. Each minute identifies one complete replacement. An incomplete newer message hides earlier requests until repaired by a valid message with the same or newer timestamp. Older updates and duplicates are ignored. Messages older than 24 hours or over five minutes ahead of device time are ignored.

The feature depends on Muse posting a notification in its conversation or task updates channel. Normal chat, dashboard choices and native approvals may have no matching notification. Eclipse reads active notifications on reconnection and stores only the latest accepted snapshot or incomplete version marker and local display preferences. The cache is excluded from Android backups. It cannot reconstruct a message missed and removed before the listener saw it. Content can appear on Home and in normal Muse previews. No additional server, device polling or ongoing network connection is used by this feature.

## Review requests from Home

1. For a compact shortcut, open your dashboard Space in Muse and choose **Add shortcut** while Eclipse is Home. Hold the clock, choose **Home widget**, then pick that Space under **Compact dashboard**. Tap **Dashboard** to open it. This shortcut takes no favorite slot.
2. To use a snapshot instead, hold **Dashboard** and choose **Restore full widget**. For a new widget, choose **Home widget → Muse Space** and select your dashboard.
3. Tap the snapshot on Home to open that dashboard inside Muse. Review and answer requests there. For consequential actions, use the actual approval card in Muse. The widget does not expose the separate Approvals tab.
4. To use Muse's own input widget, hold the clock and choose **Use Muse Ask Bar**. The search icon beside it keeps app search available. **Remove Muse Ask Bar** restores the previous controls.

## Install on a Galaxy phone

1. Open the signed Eclipse test APK on the phone using **My Files → Downloads**. If asked, allow installation for that source only, then revoke that permission after installing.
2. Open **Muse Home · Eclipse**. You can try it before changing your default. The home screen works without enabling accessibility or notification access.
3. Hold the clock to open **Edit home**. Pick favorites and groups, add Space links, or change the Home widget.
4. Tap **Set as Home**, select **Muse Home · Eclipse**, and confirm. Alternatively choose **Settings → Apps → Choose default apps → Home app → Muse Home · Eclipse**. To switch back, select **One UI Home** in the same menu.

## Controls

- Tap **All apps** or swipe up starting on **Collections**. The bottom edge stays free for system gestures and Samsung Wallet. Verify Wallet Quick Access on your own device.
- **Search or ask** opens local app search. **Ask Muse** lets you share text explicitly when Muse advertises a text receiver. If sharing is unavailable, the fallback explicitly copies your question and opens the selected app for pasting. Local search never shares text.
- Pin up to five apps and five Spaces, mixing HTTPS links and Muse widgets. Android supplies installed app icons. Hold a group to edit its name, apps, or icon. Search the 72 group icons by name or keyword.
- Tap **Call Muse** to request the voice action. Hold the button to review shortcuts. If voice is unavailable, the button reads **Muse**. **More** in the drawer opens Kvaesitso search.

## Switch among Muse Spaces

**All spaces** opens the installed Muse app's Library, where Spaces are listed under Files. If Muse keeps the previously opened Space in front, use Back to return to its Library. Without Muse, the button opens local favorites. To change a favorite’s icon, hold the tile, select it, then choose **Space icon**.

Hold the clock and choose **Favorite Spaces**. Use **Pin current Space** to keep an existing Space snapshot, or **Add from Muse** to choose another. Type a short label for Home, approve the widget in Android and select the matching Space in Muse. Cancelling the picker leaves existing favorites unchanged.

For one-tap access, use **Add shortcut** inside the corresponding Muse Space while Eclipse is your default Home. Eclipse matches unambiguous titles from Muse's pinned shortcuts. Hold the Space label, choose the pin, then use **Open on tap** to set the destination explicitly or switch back to widget preview. Renaming a pin preserves its shortcut.

Without a shortcut, tap the label to show a snapshot and tap the snapshot to open it in Muse. When a separate Home widget is configured or the widget is explicitly off, previews open on their own screen. Removing a favorite leaves the original Space in Muse intact.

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
