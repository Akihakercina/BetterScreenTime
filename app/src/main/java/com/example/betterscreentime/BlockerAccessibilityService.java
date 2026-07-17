package com.example.betterscreentime;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class BlockerAccessibilityService extends AccessibilityService {
    private static final String TAG = "BlockerA11yService";
    private static final String PREFS = "blocker_prefs";
    private static final String KEY_BLOCKED = "blocked_apps";

    // Debounce interval to avoid relaunching overlay repeatedly (milliseconds)
    private static final long DEBOUNCE_MS = 20000;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private String lastPackageShown = null;
    private long lastShownAt = 0L;
    public static boolean isAccessibilityServiceEnabled(Context context, Class<?> serviceClass) {
        final String enabledServices = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabledServices == null) return false;
        final String expected = context.getPackageName() + "/" + serviceClass.getName();
        return enabledServices.toLowerCase().contains(expected.toLowerCase());
    }
    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.notificationTimeout = 100; // small throttle
        // Optionally limit to packages by setting info.packageNames = new String[] {"com.instagram.android"};
        setServiceInfo(info);
        Log.i(TAG, "Accessibility service connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        final int eventType = event.getEventType();
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return;
        }

        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        final String pkg = pkgCs.toString();

        // Ignore events from our own package (overlay or BlockList)
        if (pkg.equals(getPackageName())) {
            Log.i(TAG, "Ignoring event from our own package: " + pkg);
            return;
        }

        // If overlay is already shown, skip starting another one
        if (OverlayState.isShown()) {
            Log.i(TAG, "Overlay already shown — skipping start for " + pkg);
            return;
        }

        // Load blocked set (defensive copy)
        Set<String> blocked = loadBlockedSet();
        if (!blocked.contains(pkg)) {
            // not a blocked app
            return;
        }

        long now = System.currentTimeMillis();
        // Debounce: if we already showed overlay for this package recently, skip
        if (pkg.equals(lastPackageShown) && (now - lastShownAt) < DEBOUNCE_MS) {
            Log.i(TAG, "Debounced event for " + pkg);
            return;
        }

        // Mark state and update debounce timestamps BEFORE posting the start
        lastPackageShown = pkg;
        lastShownAt = now;
        OverlayState.setShown(true);

        // Post to main thread to start activity safely
        mainHandler.post(() -> {
            try {
                Intent intent = new Intent(this, OverlayActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                intent.putExtra("target_pkg", pkg); // pass the blocked package
                startActivity(intent);
                Log.i(TAG, "OverlayActivity started for " + pkg);
            } catch (Exception e) {
                Log.e(TAG, "Failed to start OverlayActivity", e);
                // clear the shown flag so we can try again later
                OverlayState.setShown(false);
                // Fallback: you may want to show a notification that user can tap to open overlay
                // showEnableOverlayNotification(pkg);
            }
        });
    }

    @Override
    public void onInterrupt() {
        // Required override. Clean up if needed.
    }

    private Set<String> loadBlockedSet() {
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> set = prefs.getStringSet(KEY_BLOCKED, Collections.emptySet());
        // Return a defensive copy to avoid concurrent modification
        return new HashSet<>(set);
    }
}
