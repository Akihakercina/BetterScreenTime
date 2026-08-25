package com.example.betterscreentime;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

public class DeviceAdminGateActivity extends AppCompatActivity {
    private static final String TAG = "DeviceAdminGate";
    private static final long ADMIN_POLL_INTERVAL_MS = 1000L;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private final Runnable pollRunnable = this::pollAdminStatus;

    private TextView messageText;
    private Button enableButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setFinishOnTouchOutside(false);

        setContentView(R.layout.activity_device_admin_gate);

        messageText = findViewById(R.id.gateMessageText);
        enableButton = findViewById(R.id.gateEnableButton);

        messageText.setText("Uninstall protection is currently OFF.\nTap below to re-enable it.");
        enableButton.setOnClickListener(v -> launchRealConsentScreen());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // Blocked while protection is off — same pattern as OverlayActivity
                Log.i(TAG, "Back pressed but blocked while device admin is inactive");
            }
        });
    }

    private void launchRealConsentScreen() {
        ComponentName adminComponent = new ComponentName(this, AppDeviceAdminReceiver.class);
        Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
        intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent);
        intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "This must stay enabled for Better Screen Time to keep working.");
        startActivity(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Attempt screen pinning, same as OverlayActivity — makes Home/Recents not
        // actually leave this screen while pinned. Best-effort: works without special
        // provisioning on most devices (shows a one-time system confirmation), same
        // caveat as OverlayActivity already lives with.
        try {
            startLockTask();
            Log.i(TAG, "startLockTask() called");
        } catch (Exception e) {
            Log.w(TAG, "startLockTask failed (not device owner or not whitelisted)", e);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        DeviceAdminGateState.setShown(true);

        if (isAdminActive()) {
            Log.i(TAG, "Device admin confirmed active — closing gate");
            finish();
            return;
        }

        // Re-attempt pinning on every resume too, same as OverlayActivity — safe to
        // call even if already pinned, and re-pins after the consent screen returns
        // focus here.
        if (DeviceAdminDialogState.isVisible()) {
            // Don't re-pin while the real consent screen is what's actually on top —
            // pinning ourselves here would fight for foreground with it.
        } else {
            try {
                startLockTask();
            } catch (Exception e) {
                Log.w(TAG, "startLockTask on resume failed", e);
            }
        }

        // Start actively polling for the state change while visible, rather than
        // relying solely on onResume() timing to catch it. This is what fixes
        // "stays pinned even after admin gets enabled" — if there's any gap between
        // the real system state changing and a lifecycle callback firing here, this
        // catches it within ADMIN_POLL_INTERVAL_MS regardless.
        pollHandler.removeCallbacks(pollRunnable);
        pollHandler.postDelayed(pollRunnable, ADMIN_POLL_INTERVAL_MS);
    }

    private void pollAdminStatus() {
        if (isAdminActive()) {
            Log.i(TAG, "Poll detected device admin now active — closing gate");
            finish();
            return; // finish() call above stops the loop via onPause's removeCallbacks
        }
        pollHandler.postDelayed(pollRunnable, ADMIN_POLL_INTERVAL_MS);
    }

    @Override
    protected void onPause() {
        super.onPause();
        pollHandler.removeCallbacks(pollRunnable);

        // If the user tries to leave (switch app, go home) without re-enabling,
        // bring this screen back — same pattern as OverlayActivity's repin logic.
        if (!isAdminActive()) {
            uiHandler.removeCallbacks(bringBackRunnable);
            uiHandler.postDelayed(bringBackRunnable, 150);
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (!isAdminActive()) {
            uiHandler.removeCallbacks(bringBackRunnable);
            uiHandler.postDelayed(bringBackRunnable, 150);
        }
    }

    private final Runnable bringBackRunnable = this::bringToFrontIfNeeded;

    private void bringToFrontIfNeeded() {
        if (isAdminActive()) return;

        if (DeviceAdminDialogState.isVisible()) {
            // Settings/SecurityCenter/SystemUI/PermissionController is currently
            // foreground — most likely the real consent screen our own button just
            // opened. Don't cover it; let the user actually respond to it.
            Log.i(TAG, "Admin dialog host currently foreground — not re-showing gate yet");
            return;
        }

        try {
            Intent intent = new Intent(this, DeviceAdminGateActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to bring gate back to front", e);
        }
    }

    @Override
    public void finish() {
        if (!isAdminActive()) {
            Log.i(TAG, "finish() blocked — device admin still inactive");
            return;
        }
        try {
            stopLockTask();
        } catch (Exception ignored) {
        }
        super.finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pollHandler.removeCallbacks(pollRunnable);
        uiHandler.removeCallbacks(bringBackRunnable);
        DeviceAdminGateState.setShown(false);
    }

    private boolean isAdminActive() {
        android.app.admin.DevicePolicyManager dpm =
                (android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName adminComponent = new ComponentName(this, AppDeviceAdminReceiver.class);
        return dpm != null && dpm.isAdminActive(adminComponent);
    }
}