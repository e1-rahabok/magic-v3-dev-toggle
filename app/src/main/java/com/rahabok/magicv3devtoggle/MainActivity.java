package com.rahabok.magicv3devtoggle;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Single-button, foldable-friendly UI for HONOR Magic V3 (MagicOS 11).
 * Adapts cleanly between the exterior cover screen (2376x1060) and interior screen (2344x2156).
 */
public class MainActivity extends Activity {

    private static final String GRANT_CMD =
            "adb shell pm grant com.rahabok.magicv3devtoggle android.permission.WRITE_SECURE_SETTINGS";

    private DevModeController controller;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private TextView titleView;
    private Button toggleButton;
    private TextView messageView;
    private TextView statusRow;
    private Button recoveryButton;

    private boolean busy = false;
    private DevModeController.RecoveryAction currentRecovery = DevModeController.RecoveryAction.NONE;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        controller = new DevModeController(this);
        buildUi();
        refreshUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            refreshUi();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildUi();
        refreshUi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#0B0F17"));
        int pad = dp(28);
        root.setPadding(pad, pad, pad, pad);

        titleView = new TextView(this);
        titleView.setText("Magic V3 Dev Mode");
        titleView.setTextColor(Color.parseColor("#E5E7EB"));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setGravity(Gravity.CENTER);
        root.addView(titleView);

        TextView sub = new TextView(this);
        sub.setText("Developer • Wired • Wireless ADB");
        sub.setTextColor(Color.parseColor("#9CA3AF"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, dp(32));
        root.addView(sub);

        int btnSize = dp(210);
        toggleButton = new Button(this);
        toggleButton.setAllCaps(true);
        toggleButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        toggleButton.setTypeface(Typeface.DEFAULT_BOLD);
        toggleButton.setTextColor(Color.WHITE);
        toggleButton.setOnClickListener(v -> onToggleClicked());
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(btnSize, btnSize);
        root.addView(toggleButton, btnParams);

        statusRow = new TextView(this);
        statusRow.setTextColor(Color.parseColor("#CBD5E1"));
        statusRow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusRow.setGravity(Gravity.CENTER);
        statusRow.setPadding(0, dp(28), 0, dp(10));
        root.addView(statusRow);

        messageView = new TextView(this);
        messageView.setTextColor(Color.parseColor("#94A3B8"));
        messageView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        messageView.setGravity(Gravity.CENTER);
        messageView.setPadding(dp(12), dp(4), dp(12), dp(16));
        root.addView(messageView);

        recoveryButton = new Button(this);
        recoveryButton.setVisibility(View.GONE);
        recoveryButton.setAllCaps(false);
        recoveryButton.setTextColor(Color.WHITE);
        recoveryButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        GradientDrawable recBg = new GradientDrawable();
        recBg.setColor(Color.parseColor("#1E293B"));
        recBg.setCornerRadius(dp(12));
        recBg.setStroke(dp(1), Color.parseColor("#475569"));
        recoveryButton.setBackground(recBg);
        recoveryButton.setPadding(dp(20), dp(10), dp(20), dp(10));
        recoveryButton.setOnClickListener(v -> handleRecoveryClick());
        root.addView(recoveryButton);

        setContentView(root);
    }

    private void onToggleClicked() {
        if (busy) return;
        DevModeController.StatusSnapshot before = controller.readStatus();
        boolean targetEnable = !before.isAllOn();

        busy = true;
        toggleButton.setEnabled(false);
        toggleButton.setText("...");
        styleCircleButton(Color.parseColor("#D97706"), Color.parseColor("#F59E0B"));
        recoveryButton.setVisibility(View.GONE);
        messageView.setText(targetEnable ? "Turning ON..." : "Turning OFF...");

        executor.execute(() -> {
            DevModeController.ToggleResult result = controller.setAll(
                    targetEnable,
                    step -> mainHandler.post(() -> messageView.setText(step))
            );
            mainHandler.post(() -> {
                busy = false;
                toggleButton.setEnabled(true);
                applySnapshot(result.snapshot, result.summary, result.recoveryAction);
                updateKeepAlive(targetEnable, result.snapshot);
            });
        });
    }

    /** Keep Wi-Fi + CPU awake while ON; release on OFF. Also ask for the battery exemption once. */
    private void updateKeepAlive(boolean targetEnable, DevModeController.StatusSnapshot snap) {
        if (targetEnable && (snap.usbDebugOn || snap.wifiDebugOn)) {
            KeepAliveService.start(this);
            requestBatteryExemption();
        } else if (!targetEnable) {
            KeepAliveService.stop(this);
        }
    }

    private void requestBatteryExemption() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return;
        try {
            startActivity(new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            Toast.makeText(this, "Allow unrestricted battery use for Dev Toggle in Settings", Toast.LENGTH_LONG).show();
        }
    }

    private void refreshUi() {
        DevModeController.StatusSnapshot snap = controller.readStatus();
        if (!snap.hasPermission) {
            applySnapshot(
                    snap,
                    "One-time setup needed: grant WRITE_SECURE_SETTINGS from your Windows 11 laptop.",
                    DevModeController.RecoveryAction.SHOW_ADB_GRANT
            );
        } else if (snap.isAllOn()) {
            KeepAliveService.start(this);
            applySnapshot(snap, "Ready for wireless & wired ADB.", DevModeController.RecoveryAction.NONE);
        } else if (snap.isAllOff()) {
            applySnapshot(snap, "Tap to turn ON Developer, USB & Wireless debugging.", DevModeController.RecoveryAction.NONE);
        } else {
            applySnapshot(snap, "Partial state detected. Tap to turn all ON.", DevModeController.RecoveryAction.NONE);
        }
    }

    private void applySnapshot(
            DevModeController.StatusSnapshot snap,
            String message,
            DevModeController.RecoveryAction recovery) {

        currentRecovery = recovery;

        if (snap.isAllOn()) {
            toggleButton.setText("ON");
            styleCircleButton(Color.parseColor("#15803D"), Color.parseColor("#22C55E"));
        } else if (snap.isAllOff()) {
            toggleButton.setText("OFF");
            styleCircleButton(Color.parseColor("#1F2937"), Color.parseColor("#4B5563"));
        } else {
            toggleButton.setText("FIX");
            styleCircleButton(Color.parseColor("#B45309"), Color.parseColor("#F59E0B"));
        }

        statusRow.setText(String.format(
                "Dev: %s   •   USB: %s   •   Wi-Fi ADB: %s   •   Wi-Fi: %s   •   Awake: %s",
                snap.devOptionsOn ? "ON" : "OFF",
                snap.usbDebugOn ? "ON" : "OFF",
                snap.wifiDebugOn ? "ON" : "OFF",
                snap.wifiConnected ? "OK" : "NONE",
                snap.stayAwakeOn ? "ON" : "OFF"
        ));

        messageView.setText(message);

        switch (recovery) {
            case SHOW_ADB_GRANT:
                recoveryButton.setText("Copy ADB grant command");
                recoveryButton.setVisibility(View.VISIBLE);
                break;
            case OPEN_WIFI_SETTINGS:
                recoveryButton.setText("Open Wi-Fi settings");
                recoveryButton.setVisibility(View.VISIBLE);
                break;
            case OPEN_DEV_OPTIONS:
                recoveryButton.setText("Open Developer options");
                recoveryButton.setVisibility(View.VISIBLE);
                break;
            case NONE:
            default:
                recoveryButton.setVisibility(View.GONE);
                break;
        }
    }

    private void handleRecoveryClick() {
        switch (currentRecovery) {
            case SHOW_ADB_GRANT:
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("ADB grant command", GRANT_CMD));
                    Toast.makeText(this, "Copied command for Windows 11", Toast.LENGTH_SHORT).show();
                }
                break;
            case OPEN_WIFI_SETTINGS:
                startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
                break;
            case OPEN_DEV_OPTIONS:
                startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                break;
            case NONE:
            default:
                break;
        }
    }

    private void styleCircleButton(int fillColor, int strokeColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(fillColor);
        bg.setStroke(dp(4), strokeColor);
        toggleButton.setBackground(bg);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                getResources().getDisplayMetrics()
        ));
    }
}
