# Magic V3 Dev Toggle

Single-button Android APK to reliably enable/disable **Developer options**, **USB debugging**, and **Wireless debugging** on **HONOR Magic V3 (MagicOS 11)**.

## Features
- One large **ON / OFF / FIX** circular button tailored for both Magic V3 displays (`2376×1060` exterior & `2344×2156` interior).
- Ordered toggle sequencing with read-back verification and 3× retry with progressive backoff (`250ms` / `500ms` / `1000ms`).
- Pre-flight checks for `WRITE_SECURE_SETTINGS` permission and active Wi-Fi.
- MagicOS recovery pulse when Wireless debugging bounces back off, plus one-tap fallback actions.

## One-time setup (Windows 11)
```powershell
adb install app-debug.apk
adb shell pm grant com.rahabok.magicv3devtoggle android.permission.WRITE_SECURE_SETTINGS
```
