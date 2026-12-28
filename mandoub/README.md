# المندوب — Mandoub

Android app for a delivery rep (مندوب توصيل): records the day's orders, what was
collected, the commission and the day's expenses, and adds them up for the month.
Arabic, RTL, big buttons, and it works with no network at all.

- Package `com.ismail.mandoub`, versionName `1.0.0`, versionCode `1`, minSdk 21, targetSdk 34.
- **No permissions** are declared: no internet, no storage, no location.
- Every order and expense is saved on the phone in the WebView's `localStorage`
  (origin `https://appassets.androidplatform.net`, served from the APK's assets).
  Nothing is sent anywhere, and there is no account and no server.
- Backup and restore work through a code the rep can copy: `MNDB1.` + base64 JSON.

## What is here

```
app/src/main/java/com/ismail/mandoub/MainActivity.java   the whole Android side
app/src/main/assets/index.html                            the four screens
app/src/main/assets/app.css                               the design
app/src/main/assets/app.js                                the data and the maths
screenshots/seed.py, screenshots/shoot.sh                 the screenshot harness
```

`MainActivity` is a single WebView that serves `assets/` through
`WebViewAssetLoader`, so `localStorage` behaves like a normal web page and keeps
working across restarts. If the local https origin cannot be served on some
device, it falls back to `file:///android_asset/index.html` with the same files.

### The screens

1. **اليوم** — total collected (with the cash / فوري split), commission, expenses
   and the net for the day, then the day's orders. Arrows move between days.
2. **أوردر** — waybill number, customer, amount on a big keypad, cash or فوري,
   delivered or not, a note. One save button. Tap an order to edit or delete it.
3. **الشهر** — the month's totals plus one row per day with its own net.
4. **المصاريف** — an expense with a date and a type; it comes off that day's net.
5. **الإعدادات** — commission per 1000, backup / restore code, wipe (with
   confirmation), about.

Commission is `collected × rate ÷ 1000` (default 4 EGP per 1000 = 0.4%) and only
counts orders marked delivered. Net = commission − expenses.

## Building

Needs JDK 17, Android SDK platform 34 + build-tools 34.0.0, and Gradle 8.7.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk          # platform android-34, build-tools 34.0.0
export KEYSTORE_FILE=/path/to/mandoub-release.jks # see "Signing" below
export KEY_ALIAS=ismail-mandoub-release
export KEYSTORE_PASSWORD=...                      # the vault entry
export KEY_PASSWORD="$KEYSTORE_PASSWORD"
cd mandoub && gradle --no-daemon assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

Without the keystore variables a release build stops on purpose; a debug build
(`assembleDebug`) still works for a quick look.

## Signing

The keystore and its password are **not** in this repository, and must never be.

| | |
|---|---|
| Key alias | `ismail-mandoub-release` |
| Keystore type | PKCS12 |
| Algorithm | RSA 4096, SHA256withRSA |
| Valid until | 15 May 2054 (10,000 days) |
| Certificate SHA-256 | `F3:94:B4:66:54:0A:CA:43:E0:9F:8C:EE:81:FE:A9:38:44:27:4A:7D:D7:7D:49:D7:1B:2B:A4:5E:6B:E0:55:73` |
| Password | vault entry **"Mandoub APK signing key"** (password field) |
| The keystore file itself | base64 of the `.jks`, in the **username** field of that same vault entry |

To rebuild the file from the vault: `tools vault write-file --name "Mandoub APK
signing key" --key username` gives a file holding base64; `base64 -d` it back to
`.jks` and use the password field for `KEYSTORE_PASSWORD`. The GitHub Actions
secrets `MANDOUB_KEYSTORE_BASE64` and `MANDOUB_KEYSTORE_PASSWORD` hold the same
two values as a second copy.

## Releasing

```bash
git tag -a mandoub-v1.0.0 -m "Mandoub 1.0.0"
git push origin mandoub-v1.0.0
gh release create mandoub-v1.0.0 Mandoub-1.0.0.apk --title "المندوب 1.0.0" --notes-file RELEASE_NOTES.md
```

Then check `apksigner verify --print-certs` (the certificate above) and
`aapt dump badging` (package `com.ismail.mandoub`, versionCode 1, versionName 1.0.0).

## Screenshots

```bash
./screenshots/shoot.sh /tmp/mandoub-shots      # -> /tmp/mandoub-shots-png/*.png
```

It copies the real assets into a temp folder, adds a `seed.js` with sample
orders (only there, never in the APK), serves the folder on localhost and takes
412×915 shots at 2× with headless Chrome.
