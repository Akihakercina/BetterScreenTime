package com.example.betterscreentime;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.content.ContextCompat;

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

    private static final String SETTINGS_PACKAGE = "com.android.settings";
    private boolean inAccessibilitySection = false;

    private boolean isWithinActiveWindow() {
        LocalTime now = LocalTime.now();
        LocalTime start = FocusSettings.getStartTime(this);
        LocalTime end = FocusSettings.getEndTime(this);

        if (start.isBefore(end)) {
            // Normal case: window doesn't cross midnight (e.g. 00:00–22:00)
            return !now.isBefore(start) && now.isBefore(end);
        } else {
            // Wrap-around case: window crosses midnight (e.g. 22:00–06:00)
            return !now.isBefore(start) || now.isBefore(end);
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
    public void onDestroy() {
        try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
        instance = null;
        super.onDestroy();
    }
    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        BlockVpnService.ensureStarted(this);
        instance=this;
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        ContextCompat.registerReceiver(this, screenReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED);
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.notificationTimeout = 100; // small throttle
        // Optionally limit to packages by setting info.packageNames = new String[] {"com.instagram.android"};
        info.flags = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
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
    private boolean isSettingsPackage(String pkg) {
        return pkg.equals(SETTINGS_PACKAGE);
    }

    private void launchOverlayFor(String targetPkg) {
        try {
            Intent intent = new Intent(this, OverlayActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            intent.putExtra("target_pkg", targetPkg);
            startActivity(intent);
            OverlayState.setShown(true);
            Log.i(TAG, "PROTECT: OverlayActivity started for " + targetPkg);
        } catch (Exception e) {
            Log.e(TAG, "PROTECT: failed to start OverlayActivity", e);
        }
    }
    private long lastVpnCheck = 0L;
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastVpnCheck > 30_000L) {
            lastVpnCheck = nowMs;
            BlockVpnService.ensureStarted(this);
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String evPkg = event.getPackageName() == null ? "" : event.getPackageName().toString();
            String cls = event.getClassName() == null ? "" : event.getClassName().toString().toLowerCase();
            Log.i(TAG, "WINDOW_STATE: pkg=" + evPkg + ", class=" + cls
                    + ", text=" + event.getText()
                    + ", inAccessibilitySection(before)=" + inAccessibilitySection);

            boolean settingsLike = evPkg.equals(SETTINGS_PACKAGE)
                    || evPkg.contains("settings")
                    || evPkg.contains("securitycenter")
                    || evPkg.contains("systemui")
                    || evPkg.contains("inputmethod")
                    || evPkg.equals(getPackageName());

            if (evPkg.equals(SETTINGS_PACKAGE)) {
                if (cls.contains("accessibility")) {
                    inAccessibilitySection = true;   // still tracked, but no longer triggers anything
                } else if (cls.contains("mainsettings") || cls.contains("settings$")) {
                    inAccessibilitySection = false;
                }

                String title = event.getText() == null ? "" : event.getText().toString().toLowerCase();
                boolean titleIsOurApp = title.contains(getString(R.string.app_name).toLowerCase());
                boolean isOurPage = cls.contains("subsettings") && titleIsOurApp;
                Log.i(TAG, "PROTECT check: isOurPage=" + isOurPage + ", title=" + title);

                if (isOurPage) {
                    long t = System.currentTimeMillis();
                    long lastDismiss = CooldownManager.getLastDismiss(this, SETTINGS_PACKAGE);
                    boolean inGrace = t >= lastDismiss && (t - lastDismiss) < 120_000L;
                    if (!inGrace && (t - lastShownAt) > 1500) {
                        lastShownAt = t;
                        OverlayActivity.TOTAL_TASKS=10;
                        mainHandler.post(() -> launchOverlayFor(SETTINGS_PACKAGE));
                    }
                }
            } else if (!settingsLike) {
                inAccessibilitySection = false; // a real app is in front now
            }
        }
        final int eventType = event.getEventType();
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && event.getPackageName() != null) {
            String rawPkg = event.getPackageName().toString().trim();
            String lower = rawPkg.toLowerCase();
            // The shade and the keyboard don't mean the user left or entered an app
            if (!lower.contains("systemui") && !lower.contains("inputmethod")) {
                lastForegroundPkg = rawPkg;
                trackEmergency(rawPkg);
            }
        }

        // 1) Resolve package from event or from root window if needed
        CharSequence pkgCs = event.getPackageName();
        String pkg = (pkgCs != null) ? pkgCs.toString() : null;

        // Normalize and check for system UI / launcher indicators
        if (pkg != null) pkg = pkg.trim();
        
        // Initial check for system-like packages to trigger deeper root-window resolution
        boolean isSystemRelated = (pkg == null)
                || pkg.toLowerCase().contains("systemui")
                || pkg.toLowerCase().contains("launcher")
                || pkg.toLowerCase().contains("home")
                || pkg.toLowerCase().contains("recents");

        if (isSystemRelated) {
            AccessibilityNodeInfo root = null;
            try {
                root = getRootInActiveWindow();
                if (root != null) {
                    CharSequence rootPkgCs = root.getPackageName();
                    if (rootPkgCs != null) {
                        String resolved = rootPkgCs.toString();
                        Log.i(TAG, "Resolved foreground package from root: " + resolved + " (eventPkg=" + pkg + ")");
                        pkg = resolved;
                    }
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
            return;
        }

        // RE-EVALUATE system status after resolution
        boolean isNowSystem = pkg.toLowerCase().contains("systemui")
                || pkg.toLowerCase().contains("launcher")
                || pkg.toLowerCase().contains("home")
                || pkg.toLowerCase().contains("recents");

        Log.i(TAG, "Evaluating package: " + pkg);

        DeviceAdminDialogState.setVisible(looksLikeAdminDialogHost(pkg));

        // SAFETY RESET: If we are on the launcher or system UI, we are definitely NOT showing the overlay.
        if (isNowSystem) {
            OverlayState.setShown(false);
        }

        // 3) Ignore events from our own package
        if (pkg.equals(getPackageName())) {
            CharSequence cls = event.getClassName();
            // Only the overlay itself counts as "overlay shown", not MainActivity etc.
            if (cls != null && cls.toString().contains("OverlayActivity")) {
                OverlayState.setShown(true);
            }
            return;
        }

        // Emergency session running for this app: let it through
        if (EmergencyManager.isActive(this, pkg)) {
            return;
        }
        // 4) If overlay is already shown, skip unless it appears to be stuck
        long currentTime = System.currentTimeMillis();
        if (OverlayState.isShown()) {
            Log.i(TAG, "Step 4: overlay flagged as shown, age=" + (currentTime - lastShownAt));
            if (currentTime - lastShownAt > 8000) {
                Log.w(TAG, "Overlay state appears STUCK (shown for >8s) — forcing reset");
                OverlayState.setShown(false);
            } else {
                return;
            }
        }
        if (isSettingsPackage(pkg) && getRootInActiveWindow() == null) {
            // Try again shortly, once the Settings window has finished appearing
            mainHandler.postDelayed(() -> onAccessibilityEvent(event), 300);
            return;
        }
        boolean protectOwnSettings = false;
        Log.i(TAG, "Settings check: pkg=" + pkg + ", protectOwnSettings=" + protectOwnSettings);

        long lastDismiss = CooldownManager.getLastDismiss(this, pkg);
        long now = System.currentTimeMillis();
        final long COOLDOWN_MS = 300000L; // 5 min

        if (now >= lastDismiss && (now - lastDismiss < COOLDOWN_MS)) {
            Log.i(TAG, "Cooldown active for " + pkg);
            return;
        }
        if (!isWithinActiveWindow()) {
            Log.i(TAG, "Outside active blocking window — skipping for " + pkg);
            return;
        }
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
                OverlayActivity.TOTAL_TASKS=1;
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
    private static BlockerAccessibilityService instance;
    private String lastForegroundPkg = null;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            String sessionPkg = EmergencyManager.getSessionPkg(BlockerAccessibilityService.this);
            if (sessionPkg == null || action == null) return;

            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                EmergencyManager.pause(BlockerAccessibilityService.this);   // budget stops, 60 s clock keeps going
            } else {
                // SCREEN_ON / USER_PRESENT: resume only if unlocked and the session app is still in front
                KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
                boolean locked = km != null && km.isKeyguardLocked();
                if (!locked && sessionPkg.equals(lastForegroundPkg)) {
                    EmergencyManager.resume(BlockerAccessibilityService.this);
                }
            }
            rescheduleEmergency();
        }
    };

    private final Runnable emergencyExpiry = () -> {
        String sessionPkg = EmergencyManager.getSessionPkg(this);
        if (sessionPkg == null) return;
        // Woke up early (e.g. budget clock was paused meanwhile): just reschedule
        if (EmergencyManager.getSessionLeftMs(this) > 0
                && EmergencyManager.getRemainingMs(this, sessionPkg) > 0) {
            rescheduleEmergency();
            return;
        }
        EmergencyManager.endSession(this);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean screenOn = pm != null && pm.isInteractive();
        if (screenOn && sessionPkg.equals(lastForegroundPkg)) {
            Log.i(TAG, "Emergency session over — showing overlay for " + sessionPkg);
            launchOverlayFor(sessionPkg);
        }
    };

    public static void scheduleEmergencyExpiry(long ignored) {
        if (instance != null) instance.rescheduleEmergency();
    }
    private void rescheduleEmergency() {
        mainHandler.removeCallbacks(emergencyExpiry);
        String sessionPkg = EmergencyManager.getSessionPkg(this);
        if (sessionPkg == null) return;
        long delay = EmergencyManager.getSessionLeftMs(this);
        if (EmergencyManager.isRunning(this)) {
            delay = Math.min(delay, EmergencyManager.getRemainingMs(this, sessionPkg));
        }
        mainHandler.postDelayed(emergencyExpiry, Math.max(delay, 0L));
    }
    private void trackEmergency(String pkg) {
        Log.i(TAG, "trackEmergency: pkg=" + pkg + ", session=" + EmergencyManager.getSessionPkg(this));
        String sessionPkg = EmergencyManager.getSessionPkg(this);
        if (sessionPkg == null) return;
        if (sessionPkg.equals(pkg)) EmergencyManager.resume(this);
        else EmergencyManager.pause(this);
        rescheduleEmergency();
    }
    @Override
    public boolean onUnbind(Intent intent) {
        Log.w(TAG, "SERVICE UNBOUND at " + System.currentTimeMillis());
        instance = null;
        return super.onUnbind(intent);
    }
}