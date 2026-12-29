# Pennywise

An Android spending tracker that fills itself in. It reads the payment notifications your bank,
wallet and email apps already show, and keeps everything on your phone.

## Why you can trust it

- **No internet permission.** Android won't let the app open a network connection. The build fails if
  any permission appears in the final app, including one added by a library
  (`VerifyPermissions` in `app/build.gradle.kts`).
- **You choose which apps it reads.** Notifications from all other apps are dropped before their
  content is looked at (`AlertListener.kt`).
- **One-time passwords are filtered out.** Alerts recognised as containing one are never stored. This is
  pattern matching, so an unusually worded one could be missed.
- **It doesn't guess.** Alerts that mention money but aren't clear go to a Review tab.
- **Few dependencies.** Kotlin, Jetpack Compose and AndroidX Activity.

Limits to know about: the database is protected by Android's app sandbox and your phone's encryption,
with no extra password. Data isn't backed up, so export a CSV now and then.

## Get the APK

Each push builds one: **Actions → Build → latest run → pennywise-apk**. Or build it yourself with
Android Studio, or `./gradlew :app:assembleDebug`.

## Install

Install from a computer with [ADB](https://developer.android.com/tools/adb):

    adb install -r app-debug.apk

Then open Pennywise → **Settings**, turn on notification access and choose the apps to read. If Android
greys out the access switch, open the phone's App info page for Pennywise → ⋮ → **Allow restricted settings**.

### Singapore: check your bank apps still open

- Play Protect has blocked apps that use notification access when they are installed from a browser, chat
  or file manager. ADB isn't one of those routes.
- Some bank apps refuse to open while an app from outside the Play Store holds permissions they consider
  risky. Open each bank app after turning on access. If one refuses, turn access off or uninstall
  Pennywise. Installing through your own private Play Store testing track may avoid this.

## Signing

Android only updates an app if the new APK is signed with the same key. Otherwise you must uninstall
first, **which erases your data**. Before real use, create a key once and keep a copy somewhere safe:

    keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
      -alias androiddebugkey -keyalg RSA -validity 10000 -dname "CN=Pennywise"
    base64 < debug.keystore

Save the output as a repository secret named `DEBUG_KEYSTORE_BASE64`
(Settings → Secrets and variables → Actions). Never commit the key.

## Layout

- `core/`: alert parsing, duplicate detection and categories. Plain Kotlin with tests, and no Android code.
- `app/`: notification listener, database and screens.

If an alert is misread, add its wording (with numbers and names changed) to `AlertParserTest.kt`, then
fix `AlertParser.kt`.
