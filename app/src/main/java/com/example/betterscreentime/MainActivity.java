package com.example.betterscreentime;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";

    private Button app_list;
    private Button focus_time;

    private static boolean vpnConsentRequestedThisProcess = false;

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    Log.i("PermisisonLauncher", "Notification permission granted");
                } else {
                    Log.w("PermisisonLauncher", "Notification permission denied — foreground notification won't show");
                }
                startMonitorService();
            });

    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    startService(new Intent(this, BlockVpnService.class));
                } else {
                    Log.w("VPN Service", "User declined VPN permission — website blocking inactive");
                }
            });

    private void startWebsiteBlocking() {
        if (vpnConsentRequestedThisProcess) {
            Log.i(TAG, "VPN consent already requested this process — skipping duplicate prompt");
            return;
        }

        Intent consentIntent = VpnService.prepare(this);
        if (consentIntent != null) {
            // First time this process has asked, or permission was revoked
            vpnConsentRequestedThisProcess = true;
            vpnConsentLauncher.launch(consentIntent);
        } else {
            // Already consented previously — just start, no prompt needed at all
            startService(new Intent(this, BlockVpnService.class));
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // API 33+
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            } else {
                startMonitorService();
            }
        } else {
            startMonitorService();
        }

        startWebsiteBlocking();

        app_list = findViewById(R.id.app_list);
        focus_time = findViewById(R.id.focus_time);
        app_list.setOnClickListener(v -> startActivity(new Intent(MainActivity.this, BlockListActivity.class)));
        focus_time.setOnClickListener(v -> startActivity(new Intent(MainActivity.this, FocusTime.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        ensureAccessibilityEnabled();
        boolean accessibilityOn = BlockerAccessibilityService
                .isAccessibilityServiceEnabled(this, BlockerAccessibilityService.class);
        Log.i(TAG, "onResume: accessibilityOn=" + accessibilityOn);
        if (accessibilityOn) {
            requestIgnoreBatteryOptimizations();
        }
        checkMonitorServiceHeartbeat();
    }

    private boolean batteryDialogShowing = false;

    private void requestIgnoreBatteryOptimizations() {
        android.content.SharedPreferences prefs = getSharedPreferences("monitor_prefs", MODE_PRIVATE);

        // New key name, so the stale "battery_exemption_asked" flag from older builds can't block this.
        if (prefs.getBoolean("battery_dialog_answered", false) || batteryDialogShowing) {
            return;
        }

        batteryDialogShowing = true;
        new AlertDialog.Builder(this)
                .setTitle("Allow background activity")
                .setMessage("For website and app blocking to keep working reliably, this app needs to be exempt from your phone's battery restrictions. Tap Continue to open the battery settings screen, then choose \"No restrictions\" (or the equivalent option).")
                .setCancelable(false)
                .setPositiveButton("Continue", (dialog, which) -> {
                    boolean opened = false;
                    try {
                        Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                        intent.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                        opened = true;
                    } catch (Exception e) {
                        Log.w(TAG, "Could not open battery optimization request", e);
                        try {
                            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                            opened = true;
                        } catch (Exception e2) {
                            try {
                                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                fallback.setData(Uri.parse("package:" + getPackageName()));
                                startActivity(fallback);
                                opened = true;
                            } catch (Exception e3) {
                                Log.w(TAG, "No settings screen could be opened", e3);
                            }
                        }
                    }
                    // Only count it as "answered" if a settings screen really opened.
                    if (opened) {
                        prefs.edit().putBoolean("battery_dialog_answered", true).apply();
                    }
                })
                .setOnDismissListener(d -> batteryDialogShowing = false)
                .show();
    }
    private static final long HEARTBEAT_STALE_THRESHOLD_MS = 60_000L;
    private void checkMonitorServiceHeartbeat() {
        long lastHeartbeat = getSharedPreferences("monitor_prefs", MODE_PRIVATE)
                .getLong("last_heartbeat", 0L);

        if (lastHeartbeat == 0L) {
            return; // service hasn't ticked even once yet (e.g. very first launch) — nothing to compare against
        }

        long sinceLastHeartbeat = System.currentTimeMillis() - lastHeartbeat;
        if (sinceLastHeartbeat > HEARTBEAT_STALE_THRESHOLD_MS) {
            Log.w(TAG, "MonitorService heartbeat stale (" + sinceLastHeartbeat + "ms) — showing Autostart reminder");
            showAutostartReminder();
        }
    }
    private void showAutostartReminder() {
        new AlertDialog.Builder(this)
                .setTitle("Background permission needed")
                .setMessage("This app's background protection may have been stopped by your phone's battery settings. To keep it working reliably, please enable \"Autostart\" (or similar) for this app in your phone's settings.")
                .setCancelable(true)
                .setPositiveButton("Open Settings", (dialog, which) -> openAutostartSettingsIfKnown())
                .setNegativeButton("Later", (d, w) -> d.dismiss())
                .show();
    }

    private void openAutostartSettingsIfKnown() {
        String manufacturer = Build.MANUFACTURER.toLowerCase();
        Intent intent = null;

        try {
            switch (manufacturer) {
                case "xiaomi":
                    intent = new Intent();
                    intent.setComponent(new android.content.ComponentName(
                            "com.miui.securitycenter",
                            "com.miui.permcenter.autostart.AutoStartManagementActivity"));
                    break;
                case "oppo":
                    intent = new Intent();
                    intent.setComponent(new android.content.ComponentName(
                            "com.coloros.safecenter",
                            "com.coloros.safecenter.permission.startup.StartupAppListActivity"));
                    break;
                case "vivo":
                    intent = new Intent();
                    intent.setComponent(new android.content.ComponentName(
                            "com.vivo.permissionmanager",
                            "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"));
                    break;
                case "huawei":
                    intent = new Intent();
                    intent.setComponent(new android.content.ComponentName(
                            "com.huawei.systemmanager",
                            "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"));
                    break;
            }

            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return;
            }
        } catch (Exception e) {
            Log.w(TAG, "OEM-specific autostart screen not available/changed", e);
        }

        Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        fallback.setData(android.net.Uri.parse("package:" + getPackageName()));
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(fallback);
    }
    private void ensureAccessibilityEnabled() {
        if (BlockerAccessibilityService.isAccessibilityServiceEnabled(this, BlockerAccessibilityService.class)) {
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Enable Accessibility")
                .setMessage("This app needs the Accessibility service enabled to detect foreground apps and show the overlay. Tap Open Settings and enable the service for BetterScreenTime.")
                .setCancelable(true)
                .setPositiveButton("Open Settings", (dialog, which) -> {
                    try {
                        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    } catch (Exception e) {
                        Intent intent = new Intent(Settings.ACTION_SETTINGS);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    }
                })
                .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                .show();
    }

    private void startMonitorService() {
        Intent serviceIntent = new Intent(this, MonitorService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }
}