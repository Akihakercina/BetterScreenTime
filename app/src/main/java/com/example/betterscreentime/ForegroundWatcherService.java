package com.example.betterscreentime;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

public class ForegroundWatcherService extends AccessibilityService {
    private static final String TAG = "ForegroundWatcher";
    private static final long REPIN_DELAY_MS = 300L; // debounce before re-pin
    private static final long BACKOFF_MS = 2000L; // backoff after a repin attempt

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean recentlyRePinned = false;
    private final Runnable repinRunnable = this::attemptRePin;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkgCs = event.getPackageName();
            String pkg = pkgCs != null ? pkgCs.toString() : "";

            // If another package is now foreground  it's not our package, schedule repin
            if (!pkg.equals(getPackageName())) {
                Log.i(TAG, "Foreground changed to: " + pkg);
                if (!recentlyRePinned) {
                    handler.removeCallbacks(repinRunnable);
                    handler.postDelayed(repinRunnable, REPIN_DELAY_MS);
                } else {
                    Log.i(TAG, "Skipping repin due to recent repin/backoff");
                }
            }
        }
    }

    @Override
    public void onInterrupt() {
        // no-op
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.notificationTimeout = 100;
        info.flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        setServiceInfo(info);
        Log.i(TAG, "Accessibility service connected");
    }

    private void attemptRePin() {
        try {
            Log.i(TAG, "Attempting to relaunch and re-pin app");
            Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(launch);
                // Give activity a moment to start, then request lock task from activity
                // The activity should call startLockTask() in onResume when it sees a special extra
                handler.postDelayed(() -> {
                    // set a flag to avoid immediate repeated attempts
                    recentlyRePinned = true;
                    handler.postDelayed(() -> recentlyRePinned = false, BACKOFF_MS);
                }, 250);
            } else {
                Log.w(TAG, "No launch intent for package");
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to relaunch app for repin", e);
        }
    }
}
