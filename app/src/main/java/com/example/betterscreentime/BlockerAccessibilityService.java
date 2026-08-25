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
import android.view.accessibility.AccessibilityNodeInfo;

import java.time.LocalTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class BlockerAccessibilityService extends AccessibilityService {
    private static final String TAG = "BlockerA11yService";
    private static final String PREFS = "blocker_prefs";
    private static final String KEY_BLOCKED = "blocked_apps";
    private final java.util.concurrent.atomic.AtomicBoolean startingOverlay = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private String lastPackageShown = null;
    private long lastShownAt = 0L;
    private static final String TAG2 = "ForegroundWatcher";
    private static final long REPIN_DELAY_MS = 300L; // debounce before re-pin
    private static final long BACKOFF_MS = 2000L; // backoff after a repin attempt

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean recentlyRePinned = false;
    private final Runnable repinRunnable = this::attemptRePin;

    private static LocalTime ACTIVE_START = FocusTime.strtTime;
    private static LocalTime ACTIVE_END = FocusTime.enTime;
    private static final String SETTINGS_PACKAGE = "com.android.settings";

    private boolean isWithinActiveWindow() {
        LocalTime now = LocalTime.now();
        ACTIVE_START=FocusTime.strtTime;
        ACTIVE_END = FocusTime.enTime;
        if (ACTIVE_START.isBefore(ACTIVE_END)) {
            // Normal case: window doesn't cross midnight (e.g. 00:00–22:00)
            return !now.isBefore(ACTIVE_START) && now.isBefore(ACTIVE_END);
        } else {
            // Wrap-around case: window crosses midnight (e.g. 22:00–06:00)
            return !now.isBefore(ACTIVE_START) || now.isBefore(ACTIVE_END);
        }
    }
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
    private boolean looksLikeAdminDialogHost(String pkg) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase();
        return p.equals(SETTINGS_PACKAGE)
                || p.contains("settings")
                || p.contains("securitycenter")   // MIUI, and similarly-named OEM security apps
                || p.contains("systemui")
                || p.contains("permissioncontroller");
    }
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        final int eventType = event.getEventType();
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return;
        }


        // 1) Resolve package from event or from root window if needed
        CharSequence pkgCs = event.getPackageName();
        String pkg = (pkgCs != null) ? pkgCs.toString() : null;

        // Normalize and check for system UI / launcher indicators
        if (pkg != null) pkg = pkg.trim();
        boolean looksLikeSystem = (pkg == null)
                || pkg.toLowerCase().contains("systemui")
                || pkg.toLowerCase().contains("launcher")
                || pkg.toLowerCase().contains("recents");

        if (looksLikeSystem) {
            AccessibilityNodeInfo root = null;
            try {
                root = getRootInActiveWindow();
                if (root != null) {
                    CharSequence rootPkgCs = root.getPackageName();
                    if (rootPkgCs != null) {
                        String resolved = rootPkgCs.toString();
                        Log.i(TAG, "Resolved foreground package from root: " + resolved + " (eventPkg=" + pkg + ")");
                        pkg = resolved;
                    } else {
                        Log.i(TAG, "Root window has no package (eventPkg=" + pkg + ")");
                    }
                } else {
                    Log.i(TAG, "getRootInActiveWindow() returned null (eventPkg=" + pkg + ")");
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to resolve package from root window", e);
            } finally {
                if (root != null) {
                    try { root.recycle(); } catch (Exception ignored) {}
                }
            }
        }

        // 2) If still unknown, bail out
        if (pkg == null) {
            Log.i(TAG, "Could not determine foreground package; skipping event");
            return;
        }

        Log.i(TAG, "Evaluating package: " + pkg);
        DeviceAdminDialogState.setVisible(looksLikeAdminDialogHost(pkg));
        // 3) Ignore events from our own package so overlay won't trigger while in-app
        if (pkg.equals(getPackageName())) {
            Log.i(TAG, "Ignoring event from our own package: " + pkg);
            return;
        }

        // 4) If overlay is already shown, skip
        if (OverlayState.isShown()) {
            Log.i(TAG, "Overlay already shown — skipping start for " + pkg);
            return;
        }

        // 5) Check cooldown recorded when user dismissed overlay
        long lastDismiss = CooldownManager.getLastDismiss(this,pkg); // logs inside CooldownManager
        long now = System.currentTimeMillis();
        final long COOLDOWN_MS = 300000L; //Koliko korisnik moze da koristi aplikaciju pre nego sto mora ponovo da resi zadatak (5 min)
        if (now - lastDismiss < COOLDOWN_MS) {
            Log.i(TAG, "Cooldown active for " + pkg + " remaining=" + (COOLDOWN_MS - (now - lastDismiss)) + "ms");
            return;
        }
        if (!isWithinActiveWindow()) {
            Log.i(TAG, "Outside active blocking window (" + ACTIVE_START + "–" + ACTIVE_END + ") — skipping for " + pkg);
            Log.i(TAG, "(" + FocusTime.strtTime + "–" + FocusTime.enTime + ") — skipping for " + pkg);
            return;
        }
        // 6) Load blocked set and verify
        Set<String> blocked = loadBlockedSet();
        if (!blocked.contains(pkg)) {
            Log.i(TAG, "Package not blocked: " + pkg);
            return;
        }

        // 7) Final local for lambda capture
        final String resolvedPkgForIntent = pkg;

        // 8) Post to main thread and set guard only after startActivity succeeds
        mainHandler.post(() -> {
            // guard: prevent overlapping overlay starts
            if (!startingOverlay.compareAndSet(false, true)) {
                Log.i(TAG2, "Another overlay start in progress; skipping for " + resolvedPkgForIntent);
                return;
            }

            try {
                if (OverlayState.isShown()) {
                    Log.i(TAG, "Overlay already shown at post time — skipping for " + resolvedPkgForIntent);
                    return;
                }

                Intent intent = new Intent(this, OverlayActivity.class);
                // Flags to ensure the overlay activity is brought to front reliably
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                intent.putExtra("target_pkg", resolvedPkgForIntent);

                startActivity(intent);

                // mark overlay shown and update timestamps only after startActivity
                OverlayState.setShown(true);
                lastPackageShown = resolvedPkgForIntent;
                lastShownAt = System.currentTimeMillis();
                Log.i(TAG, "OverlayActivity started for " + resolvedPkgForIntent + " at " + lastShownAt);
            } catch (Exception e) {
                Log.e(TAG, "Failed to start OverlayActivity for " + resolvedPkgForIntent, e);
                OverlayState.setShown(false);
            } finally {
                // small delay before allowing another start to avoid immediate re-entry
                mainHandler.postDelayed(() -> startingOverlay.set(false), 250);
            }
        });
        // Do not schedule repin for launcher/home or obvious system packages
        if (pkg != null) {
            String lowerPkg = pkg.toLowerCase();
            if (lowerPkg.contains("launcher") || lowerPkg.contains("home") || lowerPkg.contains("com.android.launcher") || lowerPkg.contains("com.google.android.apps.nexuslauncher")) {
                Log.i(TAG2, "Not scheduling repin for launcher/home package: " + pkg);
            } else {
                handler.removeCallbacks(repinRunnable);
                handler.postDelayed(repinRunnable, REPIN_DELAY_MS);
                Log.i(TAG2, "Scheduled repin for package: " + pkg);
            }
        } else {
            Log.i(TAG2, "Pkg null — not scheduling repin");
        }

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

    private void attemptRePin() {
        try {
            Log.i(TAG2, "Attempting to relaunch overlay activity for repin");
            Intent overlay = new Intent();
            overlay.setClassName(getPackageName(), getPackageName() + ".OverlayActivity");
            overlay.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            overlay.putExtra("repin_attempt", true);
            startActivity(overlay);

            recentlyRePinned = true;
            handler.postDelayed(() -> recentlyRePinned = false, BACKOFF_MS);
        } catch (Exception e) {
            Log.e(TAG2, "Failed to relaunch overlay for repin; falling back to app launch", e);
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    launch.putExtra("repin_attempt", true);
                    startActivity(launch);
                    recentlyRePinned = true;
                    handler.postDelayed(() -> recentlyRePinned = false, BACKOFF_MS);
                } else {
                    Log.w(TAG2, "No launch intent for package");
                }
            } catch (Exception ex) {
                Log.e(TAG2, "Fallback launch also failed", ex);
            }
        }
    }

}