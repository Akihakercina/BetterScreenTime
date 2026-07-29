package com.example.betterscreentime;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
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
    private static final String ACTION_CLOSE_BLOCKED = "com.example.betterscreentime.ACTION_CLOSE_BLOCKED";
    private static final String EXTRA_TARGET_PKG = "target_pkg";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean recentlyRePinned = false;
    private final Runnable repinRunnable = this::attemptRePin;
    public static boolean isAccessibilityServiceEnabled(Context context, Class<?> serviceClass) {
        final String enabledServices = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabledServices == null) return false;
        final String expected = context.getPackageName() + "/" + serviceClass.getName();
        return enabledServices.toLowerCase().contains(expected.toLowerCase());
    }
    private static final String KEY_PENDING_CLOSE_PKG = "pending_close_pkg";
    private final BroadcastReceiver overlayControlReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            if (ACTION_CLOSE_BLOCKED.equals(action)) {
                String pkg = intent.getStringExtra(EXTRA_TARGET_PKG);
                Log.i(TAG, "overlayControlReceiver: close request for " + pkg);

                KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
                boolean locked = false;
                if (km != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        locked = km.isDeviceLocked();
                    } else {
                        locked = km.isKeyguardLocked();
                    }
                }

                if (locked) {
                    // Save pending close to prefs so it survives restarts
                    try {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                .edit().putString(KEY_PENDING_CLOSE_PKG, pkg).apply();
                        Log.i(TAG, "Device locked — saved pending close for " + pkg);
                    } catch (Exception e) {
                        Log.w(TAG, "Failed to persist pending close", e);
                    }
                    // Do not attempt performGlobalAction now; wait for unlock receiver
                    return;
                }

                // Not locked — perform HOME now
                boolean performed = false;
                try {
                    performed = performGlobalAction(GLOBAL_ACTION_HOME);
                    Log.i(TAG, "Performed GLOBAL_ACTION_HOME to close blocked app (result=" + performed + ")");
                } catch (Exception e) {
                    Log.w(TAG, "GLOBAL_ACTION_HOME failed, falling back to home intent", e);
                }
                if (!performed) {
                    try {
                        Intent home = new Intent(Intent.ACTION_MAIN);
                        home.addCategory(Intent.CATEGORY_HOME);
                        home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        getApplicationContext().startActivity(home);
                        Log.i(TAG, "Fallback home intent started");
                    } catch (Exception ex) {
                        Log.e(TAG, "Fallback home intent also failed", ex);
                    }
                }
            }

        }
    };
    private final BroadcastReceiver unlockReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent != null ? intent.getAction() : null;
            if (Intent.ACTION_USER_PRESENT.equals(a) || Intent.ACTION_SCREEN_ON.equals(a)) {
                // Check pending close
                SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                String pending = prefs.getString(KEY_PENDING_CLOSE_PKG, null);
                if (pending != null) {
                    Log.i(TAG, "Unlock detected; processing pending close for " + pending);
                    // Clear pending first to avoid double-processing
                    prefs.edit().remove(KEY_PENDING_CLOSE_PKG).apply();

                    // Attempt to close now
                    try {
                        boolean performed = performGlobalAction(GLOBAL_ACTION_HOME);
                        Log.i(TAG, "Performed GLOBAL_ACTION_HOME on unlock (result=" + performed + ")");
                        if (!performed) {
                            Intent home = new Intent(Intent.ACTION_MAIN);
                            home.addCategory(Intent.CATEGORY_HOME);
                            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(home);
                            Log.i(TAG, "Fallback home intent started on unlock");
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Failed to perform close on unlock", e);
                    }
                }
            }
        }
    };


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
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(ACTION_CLOSE_BLOCKED);
            registerReceiver(overlayControlReceiver, f,RECEIVER_EXPORTED);
            Log.i(TAG, "Registered overlayControlReceiver");

            IntentFilter unlockFilter = new IntentFilter();
            unlockFilter.addAction(Intent.ACTION_USER_PRESENT);
            unlockFilter.addAction(Intent.ACTION_SCREEN_ON); // optional
            registerReceiver(unlockReceiver, unlockFilter,RECEIVER_EXPORTED);
            Log.i(TAG, "Registered overlayControlReceiver and unlockReceiver");
        } catch (Exception e) {
            Log.w(TAG, "Failed to register overlayControlReceiver", e);
        }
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
        long lastDismiss = CooldownManager.getLastDismiss(getApplicationContext(),pkg); // logs inside CooldownManager
        long now = System.currentTimeMillis();
        final long COOLDOWN_MS = 20000L;
        if (now - lastDismiss < COOLDOWN_MS) {
            Log.i(TAG, "Cooldown active for " + pkg + " remaining=" + (COOLDOWN_MS - (now - lastDismiss)) + "ms");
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
                try {
                    if (OverlayState.isShown()) {
                        Log.i(TAG, "Overlay already shown at post time — skipping for " + resolvedPkgForIntent);
                        return;
                    }
                } catch (Exception ignored) {}

                // 1) Check in-memory dismissal first (fast, authoritative)
                long lastDismissNow = OverlayState.getLastDismissInMemory(resolvedPkgForIntent);
                long nowPost = System.currentTimeMillis();
                if (nowPost - lastDismissNow < COOLDOWN_MS) {
                    Log.i(TAG, "Cooldown active (in-memory) at post time for " + resolvedPkgForIntent + " remaining=" + (COOLDOWN_MS - (nowPost - lastDismissNow)) + "ms; skipping overlay");
                    return;
                }

                // 2) Fallback: check persisted prefs (in case memory wasn't set)
                try {
                    android.content.SharedPreferences prefsPost =
                            getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    long persisted = prefsPost.getLong("dismiss_ts_" + resolvedPkgForIntent, 0L);
                    if (nowPost - persisted < COOLDOWN_MS) {
                        Log.i(TAG, "Cooldown active (prefs) at post time for " + resolvedPkgForIntent + " remaining=" + (COOLDOWN_MS - (nowPost - persisted)) + "ms; skipping overlay");
                        // update in-memory so future checks are immediate
                        OverlayState.recordDismissInMemory(resolvedPkgForIntent, persisted);
                        return;
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Failed to read lastDismiss in post for " + resolvedPkgForIntent, e);
                }

                // 3) No recent dismissal — start overlay
                Intent intent = new Intent(this, OverlayActivity.class);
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
        // Required override.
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
    @Override
    public void onDestroy() {
        try {
            unregisterReceiver(overlayControlReceiver);
            unregisterReceiver(unlockReceiver);
            Log.i(TAG, "Unregistered overlayControlReceiver");
        } catch (Exception ignored) {}
        super.onDestroy();
    }

}
