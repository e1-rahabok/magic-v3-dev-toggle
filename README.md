# Magic V3 Dev Toggle

Single-button Android APK to reliably enable/disable **Developer options**, **USB debugging**, and **Wireless debugging** on **HONOR Magic V3 (MagicOS 11)**.

## Features
- One large **ON / OFF / FIX** circular button tailored for both Magic V3 displays (`2376×1060` exterior & `2344×2156` interior).
- Ordered toggle sequencing with read-back verification and 3× retry with progressive backoff (`250ms` / `500ms` / `1000ms`).
- Pre-flight checks for `WRITE_SECURE_SETTINGS` permission and active Wi-Fi.
- MagicOS recovery pulse when Wireless debugging bounces back off, plus one-tap fallback actions (`Copy ADB grant command`, `Open Wi-Fi settings`, `Open Developer options`).

---

## One-Time Setup (Windows 11 PowerShell)

### 1. Install the APK
Connect your Honor Magic V3 via USB (or existing wireless ADB) and run:
```powershell
adb install app-debug.apk
```

### 2. Grant the secure-settings permission (one-time only)
```powershell
adb shell pm grant com.rahabok.magicv3devtoggle android.permission.WRITE_SECURE_SETTINGS
```

After this step, the single button works completely standalone on your Magic V3—even after reboots.

---

## Daily Windows 11 Wireless Workflow

### Connect wirelessly
On the phone, tap the **ON** button in **Dev Toggle**, then check **System & updates > Developer options > Wireless debugging** for the IP and port (e.g. `192.168.1.50:41234`):
```powershell
adb connect <PHONE_IP>:<PORT>
```

### Install an APK wirelessly
```powershell
adb install -r path\to\your-app.apk
```

### Grab a screenshot from the Magic V3
```powershell
adb exec-out screencap -p > screenshot.png
```

### Check current debugging states
```powershell
adb shell settings get global development_settings_enabled
adb shell settings get global adb_enabled
adb shell settings get global adb_wifi_enabled
```

### Pair for the first time (if your laptop isn't paired yet)
```powershell
adb pair <PHONE_IP>:<PAIRING_PORT>
```

---

## Resiliency & MagicOS 11 Troubleshooting
- **Wi-Fi required for Wireless debugging:** Android/MagicOS 11 refuses to turn on `adb_wifi_enabled` without an active Wi-Fi connection. If Wi-Fi is off, the app enables Developer options & USB debugging and shows an **Open Wi-Fi settings** button.
- **Permission revoked after OS update:** If MagicOS revokes `WRITE_SECURE_SETTINGS`, the app detects it and shows a **Copy ADB grant command** button—just re-run step 2 above from Windows 11.
- **Partial state (`FIX` button):** If any of the 3 settings fails to stick or drifts out of sync, the button turns amber and shows **FIX** to bring everything back in sync.
