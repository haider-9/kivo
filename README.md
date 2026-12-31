# Kivo

A private, offline-first Android workout log built with Kotlin and Jetpack Compose. The Cookie theme uses soft layered surfaces, scalloped controls, a large rest timer and four accent choices. Android 10 (API 29) or later.

## First session

1. In **Gym → Edit week**, tap any weekday to rename it, add or remove exercises, or adjust sets, reps and rest. Weekly edits repeat by default. Turn off **Repeat every …** to change one date. Date overrides take priority.
2. Choose **Generate a week** to preview a Monday–Sunday plan. Beginner, Easy, Moderate and Hard change the schedule, set counts and rest. The goal and session length adjust reps, rest and exercise count. Applying a new week preserves date overrides and logged workouts.
3. In **Gym**, tap **Start workout**. Tap weight or reps to edit. **Done** logs one set and starts the rest countdown while work remains. The down arrow minimizes the session. The three dots let you change exercises, finish early or discard the draft.
4. In **Running**, select **Create running plan**, choose an intensity, confirm your details and pick a comfortable effort length. Shorter limits shift time from jogging and running to walking. Preview the schedule before saving. Custom sessions work independently of the plan.
5. Open **Journal** to check in, compare photos taken from the same angle, or review body and training trends. Tap the calendar to enter a previous day. **Timelapse** plays a slideshow inside the app.
6. The gear on **Gym** controls theme, weight units, daily reminder, app lock and backups. Rest times are adjustable per routine. Body measurements use centimetres.

## New in 0.2.0

Install this update over 0.1.0 to keep local data. Export an encrypted backup first if you have started tracking. Existing records and backups can be read without a destructive migration. Older builds do not understand food records or the new preferences.

- **Suggest progression** in Settings is on by default. For an unstarted exercise with uniform sets, the app checks the latest two separate days with that lift. Both need the same load and all the target reps and sets. It offers 2.5 kg or 5 lb if the step is at most 5% of the load, or a single additional rep for lighter sets below 30 reps. Applying a suggestion is optional and only changes the current exercise.
- **Gym → Exercises → Body map** opens a stylized front and back muscle selector. Tap a region or a named button to filter local exercises. The groups correspond to library categories.
- **Journal → Food** tracks portions and manually entered calories, protein, carbohydrates and fat. Enter the totals for your serving. Choose targets, move between dates, reuse recent items, or tap a row to edit or delete it.
- **Journal → Add check-in → Take photo** asks for camera access. Match the guides or adjust the opacity of the last saved photo of the same pose. Switch between front and rear cameras and select a delay. Captures use the live preview resolution, excluding overlay and controls. The gallery option does not require camera permission.
- **Journal → Photos → Compare → Timelapse** needs at least two dates for one angle. Choose the display time per photo and export a silent 720 × 960 H.264 MP4 through Android's file picker. Keep the screen open during encoding. The resulting file is outside the app lock and backup encryption. The encoder uses one photo at a time and requires a compatible system codec.
- **Settings → Appearance** offers Cookie, Material, Editorial and ZZZ. Cookie remains the default. Cookie and Material have selectable accents. Editorial uses paper tones and serif titles. ZZZ uses angular shapes and higher contrast.
- **Widgets** are available from the launcher's widget picker. Today opens the plan or active session. This week opens training history. With app lock on, both display a generic prompt.
- **Settings → Lock screen & Wear OS** enables optional workout notifications with actions. Allow notifications and enable phone notification mirroring for Kivo on a paired watch. Log the displayed set, switch exercises, extend rest or skip it. Finish and save in the phone app. Kivo uses Wear OS notification bridging. It has no separate watch install, standalone tracking or sensor integration. Visibility and available actions depend on Android, watch and notification settings. Dismissing the notification hides controls until the next workout update. App lock disables external controls.

## Privacy and recovery

- No account, cloud sync, ads or analytics. SQLite stores routines, dated check-ins, settings and a resumable session. Saved photos are resized to a maximum edge of 1600 pixels, re-encoded as JPEG and kept in private app storage. Originals selected in the gallery stay there.
- **App lock** uses the device's biometrics or screen credential. Android's secure window flag blocks ordinary screenshots. Local files rely on Android sandboxing and device encryption. The lock is an access control, not separate database encryption.
- **Export encrypted backup** includes the journal, draft and photos in a password-protected file. Save it outside app storage, verify that the export completed, and keep the passphrase safe. Android removes app data on uninstall. A new device or a differently signed build needs a backup before uninstalling.
- **Restore from backup** replaces the local journal after authentication and file validation. The receiving device keeps its app lock, remote-control preference and notification schedule. Food entries and appearance settings travel with the backup. Back up existing data first.
- Opting into workout controls exposes the active exercise and set details to anyone who can access your lock screen or mirrored notifications. Enable app lock to prevent external logging.
- Every built-in exercise has a bundled movement illustration. Opening a guide can load a matching GIF from [Exercise Library](https://github.com/mohamedatef90/exercise-library) or start and end photos from [Free Exercise DB](https://github.com/yuhonas/free-exercise-db) over GitHub or jsDelivr. Online search downloads the Exercise Library index and matches the search term locally. The personal profile stays in the private journal and encrypted backups.
- Reminders use an approximate Android alarm. The in-session rest countdown uses an absolute deadline and gives foreground haptic feedback. There is no always-running background timer service.

## Build

Use JDK 17, Android SDK 35, Build Tools 35.0.0 and the included Gradle wrapper. Open the root folder in Android Studio or set ANDROID_HOME to the SDK location.

```sh
./gradlew testDebugUnitTest assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` on your own device. A release build uses R8 and resource shrinking. Supply a private signing key in Android Studio for distribution. Keep the key and passwords outside the repository. Updates must use the same application ID and signing certificate.

## Update Kivo from GitHub

Install a signed build containing the updater once, then open **Gym → Settings → App updates**. Turn on **Auto-update Kivo** and allow Kivo to install apps when Android asks. This setting applies only to this device. You can revoke access in Android’s **Install unknown apps** settings.

- Android schedules checks roughly every 12 hours on unmetered networks when battery is sufficient. Checks may be delayed by power management. **Check for updates** works on mobile data even if automatic checks are off.
- Kivo downloads the latest stable public release from [haider-9/kivo](https://github.com/haider-9/kivo/releases) to private storage. It checks the file size, GitHub’s SHA-256 digest when supplied, app ID, version and signing certificate. No GitHub token or journal data is sent.
- Android 12 and later can allow unattended self-updates when Kivo is closed and no gym session or run is in progress. If Android requires confirmation, open Kivo and choose **Install now**. The previous installation stays in place if the update fails.

To distribute a new version, increase both `versionCode` and `versionName` in `app/build.gradle.kts`, build and sign the APK with the same key as the installed app, and attach it to a public, stable GitHub release marked latest. For example, use tag `v0.3.1` with `versionName = "0.3.1"` and asset `Kivo-0.3.1.apk`. Pushing a source commit or tag alone does not distribute an APK.

## Implementation

- `Training.kt` contains the scheduling and workout rules. `Codec.kt` holds versioned record codecs. `Store.kt` writes changed records in a SQLite transaction on an IO dispatcher. Timer ticks do not write to disk.
- `Design.kt` holds the palette, geometry and components. The Cookie look is inspired by [iNiR](https://github.com/snowarch/iNiR) and Material 3 Expressive. The shapes are drawn in Compose.
- `Backup.kt` uses the JCA implementation of PBKDF2-HMAC-SHA256 and AES-GCM. Each photo is authenticated in order and processed individually.
- `TrainingTest.kt` exercises plans, progression, food totals, units, duplicate notification actions, old records, serialization, backup round trips and rejection of damaged data.
- Estimated 1RM uses Epley for recorded sets up to 12 reps. Volume is external load times completed repetitions. A personal record means a higher load than any earlier logged set for that exercise.

## Device checks before relying on the journal

Start a practice session, log a set, background and reopen the app, and confirm the rest deadline and weights. Try the camera and picker with app lock turned on. Save two test dates and compare them. Export and restore a test journal before adding irreplaceable photos. Check the optional GIF service on the phone's network.

Verify that the exported MP4 plays and the camera reference is correctly oriented. Check both widgets, then enable controls and try logging a set from a paired watch. Enabling app lock should redact the widgets and remove workout actions.

## Publish the source

Run `./publish.sh --dry-run` to review the files and destination without changing the checkout or contacting GitHub. Run `./publish.sh` to commit and push the project to `haider-9/kivo` on `main`. Git uses your configured credentials. Later updates can use `./publish.sh "Describe the changes"`. A retry after a failed push reuses the existing commit.

Kivo uses the Android application ID `dev.haider.setbook` and can restore backups from earlier versions. Keep the original signing key private and use it for updates.
