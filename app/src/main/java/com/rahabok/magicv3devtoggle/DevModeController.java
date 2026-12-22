package com.rahabok.magicv3devtoggle;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.Settings;

/**
 * Resilient controller for toggling Developer Options, USB Debugging, and Wireless Debugging
 * on HONOR Magic V3 (MagicOS 11).
 *
 * Uses ordered sequencing, read-back verification, and progressive-backoff retries so transient
 * MagicOS settings delays or refused writes are detected and recovered from automatically.
 */
public class DevModeController {

    public static final String KEY_DEV_OPTIONS = Settings.Global.DEVELOPMENT_SETTINGS_ENABLED;
    public static final String KEY_USB_DEBUG = Settings.Global.ADB_ENABLED;
    public static final String KEY_WIFI_DEBUG = "adb_wifi_enabled";
    /** Developer options "Stay awake": keep the screen on (so it never locks) while charging. */
    public static final String KEY_STAY_AWAKE = Settings.Global.STAY_ON_WHILE_PLUGGED_IN;

    /** BATTERY_PLUGGED_AC | USB | WIRELESS | DOCK = 1 | 2 | 4 | 8 */
    private static final int STAY_AWAKE_ALL_SOURCES = 15;

    private static final String PREFS = "dev_toggle";
    private static final String PREF_PREV_STAY_AWAKE = "prev_stay_awake";

    private static final int MAX_RETRIES = 3;
    private static final long[] BACKOFF_MS = {250L, 500L, 1000L};

    public enum RecoveryAction {
        NONE,
        SHOW_ADB_GRANT,
        OPEN_WIFI_SETTINGS,
        OPEN_DEV_OPTIONS
    }

    public static final class StatusSnapshot {
        public final boolean devOptionsOn;
        public final boolean usbDebugOn;
        public final boolean wifiDebugOn;
        public final boolean hasPermission;
        public final boolean wifiConnected;
        public final boolean stayAwakeOn;

        public StatusSnapshot(
                boolean devOptionsOn,
                boolean usbDebugOn,
                boolean wifiDebugOn,
                boolean hasPermission,
                boolean wifiConnected,
                boolean stayAwakeOn) {
            this.devOptionsOn = devOptionsOn;
            this.usbDebugOn = usbDebugOn;
            this.wifiDebugOn = wifiDebugOn;
            this.hasPermission = hasPermission;
            this.wifiConnected = wifiConnected;
            this.stayAwakeOn = stayAwakeOn;
        }

        public boolean isAllOn() {
            return devOptionsOn && usbDebugOn && wifiDebugOn;
        }

        public boolean isAllOff() {
            return !devOptionsOn && !usbDebugOn && !wifiDebugOn;
        }
    }

    public static final class ToggleResult {
        public final boolean success;
        public final String summary;
        public final RecoveryAction recoveryAction;
        public final StatusSnapshot snapshot;

        public ToggleResult(
                boolean success,
                String summary,
                RecoveryAction recoveryAction,
                StatusSnapshot snapshot) {
            this.success = success;
            this.summary = summary;
            this.recoveryAction = recoveryAction;
            this.snapshot = snapshot;
        }
    }

    public interface ProgressListener {
        void onStep(String message);
    }

    private final Context context;
    private final ContentResolver resolver;

    public DevModeController(Context context) {
        this.context = context.getApplicationContext();
        this.resolver = this.context.getContentResolver();
    }

    public StatusSnapshot readStatus() {
        return new StatusSnapshot(
                readGlobalInt(KEY_DEV_OPTIONS) == 1,
                readGlobalInt(KEY_USB_DEBUG) == 1,
                readGlobalInt(KEY_WIFI_DEBUG) == 1,
                hasWriteSecureSettingsPermission(),
                isWifiConnected(),
                readGlobalInt(KEY_STAY_AWAKE) != 0
        );
    }

    public boolean hasWriteSecureSettingsPermission() {
        return context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isWifiConnected() {
        ConnectivityManager cm =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network active = cm.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    /**
     * Enables or disables all three developer debugging settings with verification and retry.
     * Intended to be called from a background thread.
     */
    public ToggleResult setAll(boolean enable, ProgressListener listener) {
        if (!hasWriteSecureSettingsPermission()) {
            return new ToggleResult(
                    false,
                    "Missing WRITE_SECURE_SETTINGS permission. Run the one-time ADB grant from your Windows 11 laptop.",
                    RecoveryAction.SHOW_ADB_GRANT,
                    readStatus()
            );
        }

        if (enable) {
            return turnAllOn(listener);
        } else {
            return turnAllOff(listener);
        }
    }

    private ToggleResult turnAllOn(ProgressListener listener) {
        emit(listener, "Enabling Developer options...");
        if (!writeAndVerify(KEY_DEV_OPTIONS, 1)) {
            return new ToggleResult(
                    false,
                    "Could not enable Developer options after " + MAX_RETRIES + " attempts.",
                    RecoveryAction.OPEN_DEV_OPTIONS,
                    readStatus()
            );
        }

        emit(listener, "Enabling Stay awake (while charging)...");
        boolean awakeOk = enableStayAwake();

        sleepQuietly(300L);
        emit(listener, "Enabling USB debugging...");
        boolean usbOk = writeAndVerify(KEY_USB_DEBUG, 1);

        if (!isWifiConnected()) {
            StatusSnapshot snap = readStatus();
            String msg = usbOk
                    ? "Developer & USB debugging ON. Connect to Wi-Fi to enable Wireless debugging."
                    : "Developer options ON, but USB debugging did not stick and Wi-Fi is disconnected.";
            return new ToggleResult(false, msg + awakeNote(awakeOk), RecoveryAction.OPEN_WIFI_SETTINGS, snap);
        }

        sleepQuietly(300L);
        emit(listener, "Enabling Wireless debugging...");
        boolean wifiOk = writeAndVerify(KEY_WIFI_DEBUG, 1);

        // MagicOS recovery: if wireless debugging bounced off, pulse Developer options check once
        if (!wifiOk) {
            emit(listener, "Retrying Wireless debugging (MagicOS recovery)...");
            sleepQuietly(600L);
            writeGlobalInt(KEY_DEV_OPTIONS, 1);
            sleepQuietly(250L);
            wifiOk = writeAndVerify(KEY_WIFI_DEBUG, 1);
        }

        StatusSnapshot snap = readStatus();
        if (snap.isAllOn()) {
            return new ToggleResult(
                    true,
                    "All ON — ready for Windows 11 wireless & wired ADB." + awakeNote(awakeOk),
                    RecoveryAction.NONE,
                    snap
            );
        }

        StringBuilder issue = new StringBuilder("Partial ON: ");
        if (!usbOk) issue.append("USB debugging failed. ");
        if (!wifiOk) issue.append("Wireless debugging refused to stay ON.");
        issue.append(awakeNote(awakeOk));
        return new ToggleResult(false, issue.toString().trim(), RecoveryAction.OPEN_DEV_OPTIONS, snap);
    }

    private ToggleResult turnAllOff(ProgressListener listener) {
        emit(listener, "Disabling Wireless debugging...");
        boolean wifiOk = writeAndVerify(KEY_WIFI_DEBUG, 0);

        sleepQuietly(200L);
        emit(listener, "Disabling USB debugging...");
        boolean usbOk = writeAndVerify(KEY_USB_DEBUG, 0);

        sleepQuietly(200L);
        emit(listener, "Disabling Developer options...");
        boolean devOk = writeAndVerify(KEY_DEV_OPTIONS, 0);

        emit(listener, "Restoring Stay awake setting...");
        restoreStayAwake();

        StatusSnapshot snap = readStatus();
        if (snap.isAllOff()) {
            return new ToggleResult(
                    true,
                    "All OFF — Developer, USB, and Wireless debugging disabled.",
                    RecoveryAction.NONE,
                    snap
            );
        }

        StringBuilder issue = new StringBuilder("Partial OFF: ");
        if (!wifiOk) issue.append("Wireless ");
        if (!usbOk) issue.append("USB ");
        if (!devOk) issue.append("Developer ");
        issue.append("did not turn off.");
        return new ToggleResult(false, issue.toString().trim(), RecoveryAction.OPEN_DEV_OPTIONS, snap);
    }

    private String awakeNote(boolean awakeOk) {
        return awakeOk
                ? " Stay awake ON while charging."
                : " (Stay awake could not be enabled.)";
    }

    /**
     * Turns on "Stay awake" for every power source. Remembers the previous value (once) so
     * OFF can put it back. Failure here never fails the ON sequence.
     */
    private boolean enableStayAwake() {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int current = readGlobalInt(KEY_STAY_AWAKE);
        if (current != STAY_AWAKE_ALL_SOURCES && !prefs.contains(PREF_PREV_STAY_AWAKE)) {
            prefs.edit().putInt(PREF_PREV_STAY_AWAKE, current).apply();
        }
        return writeAndVerify(KEY_STAY_AWAKE, STAY_AWAKE_ALL_SOURCES);
    }

    private void restoreStayAwake() {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.contains(PREF_PREV_STAY_AWAKE)) {
            int prev = prefs.getInt(PREF_PREV_STAY_AWAKE, 0);
            if (writeAndVerify(KEY_STAY_AWAKE, prev)) {
                prefs.edit().remove(PREF_PREV_STAY_AWAKE).apply();
            }
        }
    }

    private boolean writeAndVerify(String key, int targetValue) {
        for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
            boolean wrote = writeGlobalInt(key, targetValue);
            sleepQuietly(BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length - 1)]);
            if (wrote && readGlobalInt(key) == targetValue) {
                return true;
            }
        }
        return readGlobalInt(key) == targetValue;
    }

    private boolean writeGlobalInt(String key, int value) {
        try {
            return Settings.Global.putInt(resolver, key, value);
        } catch (SecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    private int readGlobalInt(String key) {
        try {
            return Settings.Global.getInt(resolver, key, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    private void emit(ProgressListener listener, String msg) {
        if (listener != null) {
            listener.onStep(msg);
        }
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
