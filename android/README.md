# English Daily — Android app

The web app in the repository root, wrapped in a WebView that loads the files
from the APK itself (no network). The site files are **not** duplicated in git:
the build workflow copies them into `app/src/main/assets/` at build time, so the
APK always carries whatever is on `main`.

## What is here

- `app/src/main/java/com/ismail/english/MainActivity.java` — the whole app: one
  WebView served from `https://appassets.androidplatform.net/assets/` through
  `WebViewAssetLoader`, so `fetch()`, `localStorage` and relative URLs behave
  like they do in a browser. External links open in the phone's browser.
  WebView has no `speechSynthesis` and no `webkitSpeechRecognition`, so
  `MainActivity.Bridge` (exposed to the page as `window.AndroidBridge`) gives it
  Android's `TextToSpeech` (`speak`, `speakEx`, `stopSpeak`) and
  `SpeechRecognizer` (`startListening`, `stopListening`, `askMic`). Results go
  back through `window.__speechResult/__speechStart/__speechError`; the same
  page in a browser keeps using the browser APIs.
- `app/src/main/AndroidManifest.xml` — `INTERNET` (the update check, which reads
  `version.json` from GitHub Pages, and speech recognition), `RECORD_AUDIO` (the
  microphone for "اختبر نطقي" and "سجّل"), `POST_NOTIFICATIONS` (reminders and
  the new-version notice), `RECEIVE_BOOT_COMPLETED` (re-book the reminders after
  a restart), plus the `<queries>` entries Android 11+ needs before an app can
  see the phone's speech engine and recogniser.
- `Notify.java` — the two notification channels (reminders, updates) and posting.
- `Reminders.java` — the three daily slots (9/15/21), the message pools, and the
  AlarmManager booking (`setAndAllowWhileIdle`, so no exact-alarm permission).
- `ReminderReceiver.java` — fires a slot: post the reminder, book the next one.
- `BootReceiver.java` — after BOOT_COMPLETED / MY_PACKAGE_REPLACED: re-book the
  reminders and the daily update check.
- `UpdateCheck.java` + `UpdateWorker.java` — WorkManager, once a day, reads the
  published `version.json` and posts one notification per new version.
- `signing/release.jks` — the app's signing key, so a new APK installs over the
  old one and keeps the saved words. Key alias `ismail`; the password is in
  `app/build.gradle`.
- `.github/workflows/build-apk.yml` (repo root) — builds the APK on GitHub
  Actions and publishes it as the release `v1.3.0-apk` (latest: `v1.6.0-apk`).

## Releasing a new version

1. Update `version.json` and `english.html` as usual.
2. Bump `versionCode` (must go up) and `versionName` in `app/build.gradle`.
3. Update the APK name in the workflow (`out/EnglishDaily-<version>.apk`), the
   tag (`v<version>-apk`) and `RELEASE_NOTES.md`.
4. Push to `main`; the workflow rebuilds and replaces the release.

## GitHub Actions workflow

`build-apk.workflow.yml` is the CI build (it produces the release APK). It sits
outside `.github/workflows/` because the token used to push this folder has
`contents: write` but not `workflow` scope, so GitHub refuses to accept a file
in `.github/workflows/`. To turn it on: move it to
`.github/workflows/build-apk.yml` from the GitHub web UI (or push it with a
token that has the `workflow` scope). Until then the APK is built with the same
steps locally and attached to the release by hand.
