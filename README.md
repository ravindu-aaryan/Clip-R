# ClipVault

ClipVault is a personal clipboard history app for Android. It keeps a local, encrypted list of text you copy in other apps, lets you search and re-copy items from a floating bubble, and can pin items so they survive pruning.

It is built for personal sideloading. It is not intended for the Play Store: the capture method relies on the Accessibility service, which Play policy does not allow for this kind of use.

Stack: Kotlin, Jetpack Compose, Material 3, Hilt, Room with SQLCipher, DataStore. minSdk 26, targetSdk and compileSdk 36, JVM 17.

## Status: not yet compiled

The code was written without being compiled or run. Expect small compile errors (imports, API signatures, versions) on the first build. Versions in `gradle/libs.versions.toml` are taken from the spec and should be checked against current releases.

## Features

- Captures text copied in other apps through the Accessibility service (Android 13+ clipboard overlay, "Copy" actions, and optional selection detection).
- Manual capture: long-press the bubble to save the current clipboard.
- Floating bubble (draggable, snaps to the screen edge) that opens a compact panel with search, a pinned-first list, copy, and pin/unpin.
- Quick Settings tile that toggles the bubble.
- Automatic type detection: URL, email, phone, OTP (4–8 digits), or text.
- Masked previews (optional) so values are not shown on screen by default.
- Per-app blocklist. Apps that set the sensitive-content flag on a clip are skipped.
- Maximum item count (10–500), optional expiry (1 h to 7 days), and "clear unpinned" / "clear all".
- Biometric or device-credential lock with an inactivity timeout (15 s to 5 min). The app also locks when the screen turns off.
- No network permission.

## Building and opening the project

The Gradle wrapper jar and the `gradlew` / `gradlew.bat` scripts are not included in the repository. Generate them once, either in Android Studio or from the command line.

Option A, Android Studio:
1. Open the `clipvault` folder with File > Open.
2. Let Gradle sync. Studio creates the wrapper files if they are missing.

Option B, command line (needs a local Gradle install, version 8.13 or newer that can run the wrapper task):
```
cd /home/claude/clipvault
gradle wrapper --gradle-version 8.13
```

After that, `./gradlew` works from the project root. Then build the debug APK with `./gradlew assembleDebug`.

Release builds are signed with `keystore.properties` in the project root if it exists (keys: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Otherwise they use the debug key.

## Install and first-run setup

1. Install the debug APK (`app/build/outputs/apk/debug/`) on an Android 8.0+ device. Allow installs from your file manager or browser when Android asks.
2. Open ClipVault. The Setup screen lists what is still missing. Work through the items below.
3. **Display over other apps.** Tap the Overlay item. This opens "Display over other apps" for ClipVault. Turn it on. The bubble cannot appear without it.
4. **Accessibility service.** Tap the Accessibility item. This opens the Accessibility settings. On Android 13 and later, sideloaded apps are blocked from enabling Accessibility services until you allow restricted settings:
   1. Open Settings > Apps > ClipVault (App info).
   2. Tap the three-dot (⋮) menu at the top right.
   3. Tap "Allow restricted settings" and confirm with your screen lock.
   4. Go back to Settings > Accessibility > Downloaded apps (or Installed services) and turn on ClipVault.

   On Android 15 and later the option may be stricter or missing for some install methods (for example, installs through a file manager). If it does not appear, install the APK through a session-based installer such as `adb install` or a package installer app, then try again.
5. **Notifications** (Android 13+). Allow them. The ongoing "ClipVault" notification is what keeps the bubble service running. The service still works if you deny this, but the notification is hidden.
6. **Screen lock.** ClipVault refuses to unlock if the device has no screen lock. Set a PIN, pattern, or password, and ideally enrol a fingerprint.
7. **Battery optimization.** Tap the Battery item and set ClipVault to "Unrestricted" or "Don't optimize". See the limitations section below.
8. Tap Continue. The History screen opens.
9. Test it: copy a word in Chrome or Messages, then open ClipVault. The item should appear at the top of the list. If it does not, see the limitations below.

If you reinstall the app or the Keystore key is lost, the database key is regenerated and the history is deleted. The Setup screen shows a notice when this happens.

## How the bubble works

- The bubble is a small floating button drawn over other apps. It is started by the Quick Settings tile or by enabling the bubble in Settings. Its position is saved after each drag, snapped to the nearest screen edge.
- **Tap:** opens the panel. If ClipVault is locked, the tap first asks for biometric or device-credential authentication. The panel opens only after you succeed.
- **Long-press:** reads the clipboard now and saves it, with a haptic response and a short "Saved" badge. This works without the Accessibility service, but Android may show the clipboard-access toast.
- In the panel, tap an item to copy it and move it to the top. Use the pin control to keep an item, or "Open app" to go to the main app.

## Privacy and security

- **No network access.** The app declares no INTERNET permission. It cannot send data anywhere.
- **Encrypted database.** The history is stored in SQLCipher (`clipvault.db`). The database passphrase is 32 random bytes, wrapped by an AES-256/GCM key in the Android Keystore. The wrapped passphrase is stored under the app's no-backup directory.
- **Database key is not tied to your fingerprint or PIN.** This is deliberate, so capture can write while the app is locked. The lock screen is a UI gate, not a cryptographic one. The encryption protects the file at rest and against backups, not against someone with root access to a running, unlocked device.
- **No backups.** `allowBackup` is false and the backup and data-extraction rules exclude everything.
- **FLAG_SECURE** is set on the main window, the authentication screen, the bubble and panel windows, and the clipboard-reader fallback. Screenshots and screen recordings are blocked and recent-apps thumbnails are disabled.
- **Sensitive clips are skipped.** Clips marked with the Android sensitive flag (for example from password managers) are not saved. Copies made by ClipVault itself are not captured again.
- **Blocklist.** You can block apps from being captured. The app picker lists launcher apps only; the app does not request `QUERY_ALL_PACKAGES`.
- **No share action** in the history list, to avoid exporting data through other apps.

## Known limitations

- **Focus trick.** On Android 10 and later, only the focused app can read the clipboard. ClipVault briefly focuses a 1×1 invisible window to read it. This is undocumented behavior. It can flicker the source app's keyboard or selection toolbar and may break on future Android or OEM builds.
- **Clipboard toast on Android 12+.** Android shows "ClipVault pasted from your clipboard" each time an app reads the clipboard. Each capture produces this toast. The default setting only captures on strong signals (Copy actions and the system clipboard overlay) to keep this rare. Aggressive detection increases the number of toasts.
- **Copy detection is heuristic.** Capture depends on Copy button labels in English and on the system clipboard overlay. Some apps copy without any accessibility event (for example, share sheets in another process or keyboard clipboards). Those copies are missed. Use long-press to capture them.
- **OEM battery killers.** Xiaomi, Samsung, Oppo, and some other manufacturers kill background services aggressively, which stops the Accessibility service and the bubble. Set ClipVault to unrestricted battery use and lock it in the recent-apps list if your device allows. For device-specific steps, see https://dontkillmyapp.com.
- **Android 14 and later.** The overlay service is a typed foreground service. Starting it from the Quick Settings tile or from the Accessibility service can be refused when no overlay is visible. In that case the tile opens the app instead.
- **Android 16 and Advanced Protection Mode.** Advanced Protection may disable Accessibility services that are not marked as accessibility tools. ClipVault is not an accessibility tool, so capture will stop under that mode.
- **Material 3 Expressive APIs are not used.** The look is approximated with shapes, type weights, and springs. A `TODO(expressive)` marks where the API can be swapped in later.

## Running tests

JVM unit tests (no device needed):
```
./gradlew test
```

Instrumented tests (needs a connected device or emulator, API 26 or later):
```
./gradlew connectedAndroidTest
```

JVM tests cover type detection, hashing, masking, the clip filter, copy-signal detection, and the auth state machine. Instrumented tests cover the Room DAO (dedup, cap, pinned rows, expiry, LIKE escaping), the key manager, and whether the SQLCipher database opens with its key.
