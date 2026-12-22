# Project rules

## Git
- Always commit and push straight to `main`. Do not leave work on a feature branch.

## Phone app
- After any change to the app code, rebuild and update the app on the phone in the same turn:
  1. Build: `gradle assembleDebug --offline` (Gradle 9.9.4 from `~/.gradle/wrapper/dists`, with `JAVA_HOME` set to Android Studio's `jbr`).
  2. Install over the existing app (keeps the granted permission): `adb install -r app/build/outputs/apk/debug/app-debug.apk`
  3. Relaunch it: `adb shell monkey -p com.rahabok.magicv3devtoggle -c android.intent.category.LAUNCHER 1`
- If no phone is listed by `adb devices`, say so; do not skip silently.
