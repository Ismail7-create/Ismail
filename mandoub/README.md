# المندوب — Mandoub

Android app for a delivery rep (مندوب توصيل): records the day's orders, what was
collected, the commission and the day's expenses, and adds them up for the month.
Arabic, RTL, big buttons, and it works with no network at all.

- Package `com.ismail.mandoub`, versionName `1.3.5`, versionCode `21`, minSdk 21, targetSdk 34.
- **Reading the sheet (OCR).** Tesseract 5 with two models inside the APK
  (`assets/tessdata/ara.traineddata` + `eng.traineddata`), copied into the
  app's private folder on first use. The sheet is the same printed form every
  morning, so the reader fits the form's own geometry to the photo: it finds the
  header row, matches each title to its column in the form's order («بوليصة
  الشحن، قيمة المستند، عدد الكراتين، الإسم، المنطقة، العنوان، التليفون، ملاحظات
  البوليصة» plus the three tiny columns), solves the table's width and right
  edge from where the titles sit, cuts the first customer line at those edges,
  and cleans each cell by its own type. That is what keeps a wide address out of
  the area column and stops a number drifting into the cell beside it. The phone
  cell keeps both numbers; the top band gives رقم الشحنة، التاريخ، المندوب and
  the totals line gives إجمالي الصافي، إجمالي البوالص. It also reads the top band («رقم الشحنة، اسم المستلم، التاريخ،
  المندوب»). With no header row it falls back to reading the whole picture as
  text, the 1.3.0 way. A field is only filled when the reading is clear.
- **Permissions:** `INTERNET` (only «تحقق من التحديثات»: it reads one
  `version.json` and downloads the APK) and `REQUEST_INSTALL_PACKAGES` (handing
  that APK to the phone's installer). Everything else works offline: no camera
  permission, no storage, no location. (The manifest carries one self-signed, app-internal
  entry, `com.ismail.mandoub.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which
  AndroidX adds for its own broadcast receivers. It grants nothing outside the
  app and the user is never asked for it.)
- Every order and expense is saved on the phone in the WebView's `localStorage`
  (origin `https://appassets.androidplatform.net`, served from the APK's assets).
  Nothing is sent anywhere, and there is no account and no server.
- Backup and restore work through a code the rep can copy: `MNDB1.` + base64 JSON.
- An order can carry **one photo: the customer line he cut**, cut in the
  «قصّ الصورة» screen and stored as JPEG in the app's private files folder.

## What is here

```
app/src/main/java/com/ismail/mandoub/MainActivity.java   WebView, photo bridge, /photos/ handler
app/src/main/java/com/ismail/mandoub/CropActivity.java   «قصّ الصورة»: the crop box
app/src/main/java/com/ismail/mandoub/PhotoStore.java     decode + shrink + write a JPEG
app/src/main/assets/index.html                            the four screens
app/src/main/assets/app.css                               the design
app/src/main/assets/app.js                                the data and the maths
screenshots/seed.py, shoot.sh, demo_photo.py              the screenshot harness
```

`MainActivity` is a single WebView that serves `assets/` through
`WebViewAssetLoader`, so `localStorage` behaves like a normal web page and keeps
working across restarts. If the local https origin cannot be served on some
device, it falls back to `file:///android_asset/index.html` with the same files.

### The screens

1. **اليوم** — total collected (with the cash / فوري split), commission, expenses
   and the net for the day, then the day's orders. Arrows move between days.
2. **أوردر** — بوليصة الشحن, الاسم, قيمة المستند on a big keypad, cash or
   فوري, delivered or not, a note, and a photo. Under «تفاصيل البوليصة» (closed
   by default) the paper's other columns: رقم الشحنة, عدد الكراتين, المنطقة,
   العنوان, اسم اللي سلّم (per order), ملاحظات البوليصة. One save button. Tap an order to
   edit or delete it.
3. **الشهر** — the month's totals plus one row per day with its own net.
4. **المصاريف** — an expense with a date and a type; it comes off that day's net.
5. **الإعدادات** — commission per 1000, backup / restore code, wipe (with
   confirmation), about.

### The photo on an order

The rep wants one line of a printed sheet, not a page. So a photo is always cut:

1. «صورة الأوردر» → «كاميرا» (the phone's own camera app, `ACTION_IMAGE_CAPTURE`
   writing one temp file through a `FileProvider`) or «من المعرض» (the system
   photo picker on Android 13+, `ACTION_GET_CONTENT` before that). **No CAMERA
   and no storage permission is involved** — the camera app takes the picture,
   and the picker hands back a read-only URI.
2. `CropActivity` («قصّ الصورة») opens with the picture and one box on it. The
   four sides and the four corners each drag on their own, the inside moves the
   whole box, two fingers zoom (up to 6×) and pan the picture, the box shrinks
   to any size, and «الكل» puts the box and the zoom back on the whole picture;
   everything outside the box is dimmed.
3. Only what is inside the box is cropped out, shrunk to at most 1600 px on its longest side,
   written as JPEG 80 into `files/photos/`, and its name is saved on the order.

`MainActivity` serves those files to the page from
`https://appassets.androidplatform.net/photos/<name>` (a `WebViewAssetLoader`
path handler), so `<img>` and the full-size view work like on a normal web page.
The page talks to Android through `window.MandoubNative` (`photoDirUrl`,
`listPhotos`, `pick`, `deletePhoto`) and gets the answer in
`window.MandoubPhoto.onResult(token, name, error)`.

Backup and restore carry the order data, not the pictures: the code holds the
photo's file name, so restoring on the same phone keeps every photo, and on
another phone the order simply shows no photo. Restore and wipe never delete a
photo file. A photo added to an order and then abandoned (sheet closed without
saving) is deleted.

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

## Version numbering

The last number only goes 0-9; after 9 the middle number goes up and the last
restarts at 0: `1.3.0 → 1.3.9 → 1.4.0`. `versionCode` is a plain counter that
goes up by one on every build, whatever the name is.

## Releasing

```bash
git tag -a mandoub-v1.1.0 -m "Mandoub 1.1.0 (build 2)"
git push origin mandoub-v1.1.0
gh release create mandoub-v1.1.0 Mandoub-1.1.0.apk --title "المندوب 1.1.0" --notes-file RELEASE_NOTES.md
```

Then check `apksigner verify --print-certs` (the certificate above) and
`aapt dump badging` (package `com.ismail.mandoub`, versionCode 2, versionName 1.1.0).

## Screenshots

```bash
./screenshots/shoot.sh /tmp/mandoub-shots      # -> /tmp/mandoub-shots-png/*.png
```

It copies the real assets into a temp folder, adds a `seed.js` with sample
orders and a stand-in for `window.MandoubNative` (only there, never in the APK),
draws a sample waybill photo with `demo_photo.py` and cuts the strip the app
would keep, serves the folder on localhost and takes 412×915 shots at 2× with
headless Chrome. Shots: `home`, `add`, `add-photo`, `edit-photo`, `month`,
`expenses`, `settings`.
