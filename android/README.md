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
- Signing: the keystore is **not** in this repository any more. See
  [Signing key](#signing-key) below.
- `build-apk.workflow.yml` — the CI build, once it is enabled (see the end of
  this file). It is not enabled yet: the token that pushes this folder cannot
  write under `.github/workflows/`.

## Signing key

| | |
|---|---|
| Keystore file | `/downloads/keys/english-daily-release.jks` — this folder is kept between runs (unlike `/workspace`) |
| Base64 copy of it | `/downloads/keys/english-daily-release.jks.b64` |
| Keystore type | PKCS12 |
| Key alias | `ismail-english-release` |
| Algorithm | RSA 4096, SHA256withRSA |
| Valid until | 15 May 2054 (10,000 days) |
| Certificate SHA-256 | `2A:F3:2F:3C:3F:87:5A:FC:F7:95:45:4C:90:B4:30:60:72:77:F7:83:0D:FD:6F:86:5E:B8:85:05:9D:E7:88:0B` |
| Password | in the vault, entry "English Daily APK signing key v2" — never in a file in this repo |

Note: an older vault entry called "English Daily APK signing key" holds the password of
the key created on 28 Dec 2026 whose keystore file was lost; it signs nothing now.
The current key is the one above (created 28 Dec 2026, build 21).

The password reaches the build through the environment (`KEYSTORE_FILE`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) or a `keystore.properties`
file outside the repo (`KEYSTORE_PROPERTIES=/path/to/keystore.properties`).
`app/build.gradle` reads it from there and refuses a release build without it.

Backup: the keystore (base64) is in this repo's Actions secret `KEYSTORE_BASE64` (refreshed for build 21) and as `/downloads/keys/english-daily-release.jks.b64`. The password is in the vault, entry "English Daily APK signing key v2". The `KEYSTORE_PASSWORD` secret still holds the password of the lost 28 Dec key - refresh it from the vault before enabling the CI workflow.

**Keep a backup of the keystore file.** Lose it and every future update has to
be a fresh app: Play Store and Android both identify an app by its signing key.

Note: the old key (`signing/release.jks`, alias `ismail`, cert SHA-256
`0D:9F:18:04:…:54:5F`) and its password are still in the git history. They are
gone from the working tree, but anyone can read them from an old commit. The
new key replaces them; the old one must never be used again. Rewriting the
history is not done yet.

## Building the APK

```bash
# 1. site files into the APK
mkdir -p android/app/src/main/assets
cp english.html manifest.json icon-192.png icon-512.png dict.json \
   privacy.html license.html LICENSE.md sw.js version.json \
   android/app/src/main/assets/
# every page the app opens inside itself has to be in the APK
for f in english.html privacy.html license.html LICENSE.md version.json dict.json; do
  test -f "android/app/src/main/assets/$f" || { echo "missing in assets: $f"; exit 1; }
done

# 2. build (needs JDK 17, Android SDK platform 34 + build-tools 34.0.0, Gradle 8.7)
export KEYSTORE_FILE=~/.english-daily/english-daily-release.jks
export KEY_ALIAS=ismail-english-release
export KEYSTORE_PASSWORD="$(cat ~/.english-daily/pw)"   # from the vault
export KEY_PASSWORD="$KEYSTORE_PASSWORD"
cd android && gradle --no-daemon assembleRelease

# 3. check the signature
$ANDROID_HOME/build-tools/34.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

## Releasing a new version

1. Update `version.json` (build, notes, apk URL) and the `BUILD` constant in
   `english.html`.
2. Bump `versionCode` (must go up) and `versionName` in `app/build.gradle`.
3. Build and sign with the key above, then attach the APK to a new GitHub
   release (tag `v<version>-apk`, e.g. `v1.1.0-apk`), named `EnglishDaily-<version>.apk`.
4. Check the download returns 200 and the APK's certificate is the one in the
   table above.
5. Update `RELEASE_NOTES.md` and the release notes on GitHub.

## GitHub Actions workflow

`build-apk.workflow.yml` is the CI build (it produces the release APK). It sits
outside `.github/workflows/` because the token used to push this folder has
`contents: write` but not `workflow` scope, so GitHub refuses to accept a file
in `.github/workflows/`. To turn it on: move it to
`.github/workflows/build-apk.yml` from the GitHub web UI (or push it with a
token that has the `workflow` scope). Until then the APK is built with the same
steps locally and attached to the release by hand.
