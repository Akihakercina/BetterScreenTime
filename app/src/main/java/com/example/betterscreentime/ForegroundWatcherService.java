package com.example.betterscreentime;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class ForegroundWatcherService extends AccessibilityService {
    private static final String TAG = "ForegroundWatcher";
    private static final String PREFS = "blocker_prefs";
    private static final String KEY_BLOCKED = "blocked_apps";

    // Timing constants
    private static final long REPIN_DELAY_MS = 250L;
    private static final long BACKOFF_MS = 2000L;
    private static final long EVENT_DEDUPE_MS = 300L;
    private static final long COOLDOWN_MS = 20_000L;

    // Awaiting/settings guard
    private static final String KEY_AWAITING_A11Y = "awaiting_a11y_enable";
    private static final long AWAITING_TIMEOUT_MS = 30_000L; // 30s safety timeout

    // Shown cooldown to avoid immediate re-show
    private static final long SHOWN_COOLDOWN_MS = 5_000L;

    public static final String ACTION_OVERLAY_DISMISSED = "com.example.betterscreentime.ACTION_OVERLAY_DISMISSED";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Dedup / state tracking
    private String lastEventPackage = null;
    private long lastEventAt = 0L;

    private String lastPackageShown = null;
    private long lastShownAt = 0L;

    // Repin guard
    private boolean recentlyRePinned = false;
    private final Runnable repinRunnable = this::attemptRePin;

    // Broadcast receiver to listen for overlay dismissal
    private final BroadcastReceiver overlayDismissReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (ACTION_OVERLAY_DISMISSED.equals(intent.getAction())) {
                String pkg = intent.getStringExtra("target_pkg");
                try {
                    OverlayState.setShown(false);
                    OverlayState.recordDismissInMemory(pkg, System.currentTimeMillis());
                } catch (Exception ignored) {}

                try {
                    // Synchronously persist dismissal timestamp so reads immediately see it
                    android.content.SharedPreferences prefs = getApplicationContext()
                            .getSharedPreferences("blocker_prefs", Context.MODE_PRIVATE);
                    prefs.edit().putLong("dismiss_ts_" + pkg, System.currentTimeMillis()).apply();

                    // Also update any in-memory helper if you have one
                    Log.i(TAG, "Recorded dismiss (commit) for " + pkg);
                } catch (Exception e) {
                    Log.w(TAG, "Failed to record dismiss from broadcast for " + pkg, e);
                }
                Log.i(TAG, "Received overlay dismissed broadcast for " + pkg);
            }
        }

    };

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.notificationTimeout = 100;
        setServiceInfo(info);
        Log.i(TAG, "Accessibility service connected");

        // Register receiver for overlay dismissed broadcasts with explicit exportedness flag on Android 13+
        try {
            IntentFilter f = new IntentFilter(ACTION_OVERLAY_DISMISSED);
            registerReceiver(overlayDismissReceiver, f,RECEIVER_NOT_EXPORTED);
        } catch (Exception e) {
            Log.w(TAG, "Failed to register overlayDismissReceiver", e);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(overlayDismissReceiver); } catch (Exception ignored) {}
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        // 1) Only handle window state changes to avoid duplicate content events
        final int eventType = event.getEventType();
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }

        // 2) Resolve package: prefer event package if it looks like an app package, fallback to root
        String pkg = null;
        CharSequence eventPkgCs = event.getPackageName();
        if (eventPkgCs != null) {
            String candidate = eventPkgCs.toString().trim();
            if (candidate.contains(".")) pkg = candidate;
        }
        if (pkg == null) {
            AccessibilityNodeInfo root = null;
            try {
                root = getRootInActiveWindow();
                if (root != null) {
                    CharSequence rootPkgCs = root.getPackageName();
                    if (rootPkgCs != null) pkg = rootPkgCs.toString();
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to resolve package from root window", e);
            } finally {
                if (root != null) {
                    try { root.recycle(); } catch (Exception ignored) {}
                }
            }
        }
        if (pkg == null) {
            Log.i(TAG, "Could not determine foreground package; skipping event");
            return;
        }
        pkg = pkg.trim();
        long now = System.currentTimeMillis();

        // 3) Ignore obvious system/Settings packages early
        if (isSettingsOrSystemPackage(pkg) || isLauncherPackage(pkg)) {
            Log.i(TAG, "Ignoring system/Settings/launcher package: " + pkg);
            return;
        }

        // 4) Respect awaiting flag (user opened Accessibility Settings) before starting overlays
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean awaiting = prefs.getBoolean(KEY_AWAITING_A11Y, false);
        long awaitingSetAt = prefs.getLong(KEY_AWAITING_A11Y + "_ts", 0L);
        if (awaiting) {
            if (now - awaitingSetAt > AWAITING_TIMEOUT_MS) {
                prefs.edit().putBoolean(KEY_AWAITING_A11Y, false).remove(KEY_AWAITING_A11Y + "_ts").apply();
                Log.i(TAG, "Cleared stale awaiting_a11y flag after timeout");
            } else {
                Log.i(TAG, "Awaiting user in Accessibility Settings; skipping overlay");
                return;
            }
        }

        // 5) Dedupe identical events within short window
        if (pkg.equals(lastEventPackage) && (now - lastEventAt) < EVENT_DEDUPE_MS) {
            Log.i(TAG, "Duplicate event for " + pkg + " ignored");
            return;
        }
        lastEventPackage = pkg;
        lastEventAt = now;

        Log.i(TAG, "Evaluating package: " + pkg + " awaiting=" + awaiting + " lastShown=" + lastPackageShown);

        // 6) Ignore events from our own package so overlay won't trigger while in-app
        if (pkg.equals(getPackageName())) {
            Log.i(TAG, "Ignoring event from our own package: " + pkg);
            return;
        }

        // 7) If overlay is already shown, skip
        try {
            if (OverlayState.isShown()) {
                Log.i(TAG, "Overlay already shown — skipping start for " + pkg);
                return;
            }
        } catch (Exception e) {
            Log.w(TAG, "OverlayState.isShown() check failed", e);
        }

        // 8) Check cooldown recorded when user dismissed overlay
        long lastDismiss = 0L;
        try {
            lastDismiss = CooldownManager.getLastDismiss(getApplicationContext(),pkg);
        } catch (Exception e) {
            Log.w(TAG, "CooldownManager.getLastDismiss failed for " + pkg, e);
        }
        if (now - lastDismiss < COOLDOWN_MS) {
            Log.i(TAG, "Cooldown active for " + pkg + " remaining=" + (COOLDOWN_MS - (now - lastDismiss)) + "ms");
            return;
        }

        // 9) Avoid re-showing overlay for the same package within shown cooldown
        if (pkg.equals(lastPackageShown) && (now - lastShownAt) < SHOWN_COOLDOWN_MS) {
            Log.i(TAG, "Already showed overlay for " + pkg + " recently; skipping.");
            return;
        }

        // 10) Load blocked set and verify
        Set<String> blocked = loadBlockedSet();
        if (blocked.contains(pkg)) {
            Log.i(TAG, "Blocked package detected: " + pkg);

            // Start overlay immediately on main thread and cancel any repin attempts
            mainHandler.removeCallbacks(repinRunnable);
            recentlyRePinned = false;

            final String resolvedPkgForIntent = pkg;
            mainHandler.post(() -> {
                try {
                    try {
                        if (OverlayState.isShown()) {
                            Log.i(TAG, "Overlay already shown at post time — skipping for " + resolvedPkgForIntent);
                            return;
                        }
                    } catch (Exception ignored) {}

                    // Re-check cooldown right before starting overlay to avoid race with dismissal
                    long lastDismissNow = 0L;
                    try {
                        android.content.SharedPreferences prefsPost = getApplicationContext()
                                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        lastDismissNow = prefsPost.getLong("dismiss_ts_" + resolvedPkgForIntent, 0L);
                    } catch (Exception e) {
                        Log.w(TAG, "Failed to read lastDismiss in post for " + resolvedPkgForIntent, e);
                    }
                    long nowPost = System.currentTimeMillis();
                    if (nowPost - lastDismissNow < COOLDOWN_MS) {
                        Log.i(TAG, "Cooldown active at post time for " + resolvedPkgForIntent + " remaining=" + (COOLDOWN_MS - (nowPost - lastDismissNow)) + "ms; skipping overlay");
                        return;
                    }

                    Intent intent = new Intent(this, OverlayActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                    intent.putExtra("target_pkg", resolvedPkgForIntent);

                    startActivity(intent);

                    // mark overlay shown and update timestamps only after startActivity succeeds
                    try { OverlayState.setShown(true); } catch (Exception ignored) {}
                    lastPackageShown = resolvedPkgForIntent;
                    lastShownAt = System.currentTimeMillis();
                    Log.i(TAG, "OverlayActivity started for " + resolvedPkgForIntent);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to start OverlayActivity for " + resolvedPkgForIntent, e);
                    try { OverlayState.setShown(false); } catch (Exception ignored) {}
                }

            });

            return;
        }

        // 11) Not a blocked package. Schedule repin if appropriate (debounced)
        if (!recentlyRePinned) {
            mainHandler.removeCallbacks(repinRunnable);
            mainHandler.postDelayed(repinRunnable, REPIN_DELAY_MS);
            Log.i(TAG, "Scheduled repin for package: " + pkg);
        } else {
            Log.i(TAG, "Skipping repin due to recent repin/backoff");
        }
    }

    @Override
    public void onInterrupt() {
        // Required override.
    }

    private void attemptRePin() {
        try {
            Log.i(TAG, "Attempting to relaunch overlay activity for repin");
            Intent overlay = new Intent();
            overlay.setClassName(getPackageName(), getPackageName() + ".OverlayActivity");
            overlay.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            overlay.putExtra("repin_attempt", true);
            startActivity(overlay);

            recentlyRePinned = true;
            mainHandler.postDelayed(() -> recentlyRePinned = false, BACKOFF_MS);
        } catch (Exception e) {
            Log.e(TAG, "Failed to relaunch overlay for repin; falling back to package launch", e);
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    launch.putExtra("repin_attempt", true);
                    startActivity(launch);
                    recentlyRePinned = true;
                    mainHandler.postDelayed(() -> recentlyRePinned = false, BACKOFF_MS);
                } else {
                    Log.w(TAG, "No launch intent for package");
                }
            } catch (Exception ex) {
                Log.e(TAG, "Fallback launch also failed", ex);
            }
        }
    }

    private Set<String> loadBlockedSet() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Set<String> set = prefs.getStringSet(KEY_BLOCKED, Collections.emptySet());
        return new HashSet<>(set);
    }

    // Helper: detect Settings/system packages
    private boolean isSettingsOrSystemPackage(String pkg) {
        if (pkg == null) return true;
        String lower = pkg.toLowerCase();
        return lower.contains("settings") || lower.contains("com.android.settings")
                || lower.contains("systemui") || lower.contains("recents");
    }

    // Helper: detect launcher/home package
    private boolean isLauncherPackage(String pkg) {
        if (pkg == null) return true;
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(intent, 0);
            if (ri == null || ri.activityInfo == null) return false;
            String launcherPkg = ri.activityInfo.packageName;
            return pkg.equalsIgnoreCase(launcherPkg);
        } catch (Exception e) {
            Log.w(TAG, "isLauncherPackage check failed", e);
            return false;
        }
    }

    // Optional helper if you still need to check enabled state from other classes
    public static boolean isAccessibilityServiceEnabled(Context context, Class<?> serviceClass) {
        String enabledServices = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabledServices == null) return false;
        ComponentName comp = new ComponentName(context, serviceClass);
        String expected = comp.flattenToString().toLowerCase();
        return enabledServices.toLowerCase().contains(expected);
    }
}
