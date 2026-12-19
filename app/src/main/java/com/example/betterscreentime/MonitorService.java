package com.example.betterscreentime;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

public class MonitorService extends Service {
    private static final String TAG = "MonitorService";
    private static final String CHANNEL_ID = "monitor_service_channel";
    private static final int NOTIFICATION_ID = 1001;

    // How often we check device admin status and update the nag notification accordingly.
    private static final long ADMIN_CHECK_INTERVAL_MS = 5000L;

    // Grace period before the FIRST check runs after the service starts, so it doesn't
    // compete visually with MainActivity's own initial requestDeviceAdmin() prompt.
    private static final long INITIAL_CHECK_DELAY_MS = 20000L;

    private final Handler adminCheckHandler = new Handler(Looper.getMainLooper());
    private final Runnable adminCheckRunnable = this::checkDeviceAdminAndUpdateNag;

    @Override
    public void onCreate() {
        super.onCreate();
        BlockVpnService.ensureStarted(this);
        createNotificationChannelIfNeeded();
        Log.i(TAG, "MonitorService onCreate");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(TAG, "MonitorService onStartCommand");

        updateForegroundNotification();
        BlockVpnService.ensureStarted(this);

        adminCheckHandler.removeCallbacks(adminCheckRunnable);
        adminCheckHandler.postDelayed(adminCheckRunnable, INITIAL_CHECK_DELAY_MS);

        return START_STICKY;
    }

    private void updateForegroundNotification() {
        startForeground(NOTIFICATION_ID, buildPersistentNotification());
    }

    private void checkDeviceAdminAndUpdateNag() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName adminComponent = new ComponentName(this, AppDeviceAdminReceiver.class);

        boolean accessibilityEnabled = BlockerAccessibilityService.isAccessibilityServiceEnabled(
                this, BlockerAccessibilityService.class);

        // Update the main foreground notification to reflect the latest A11y status
        updateForegroundNotification();

        if (dpm != null && !dpm.isAdminActive(adminComponent)) {
            if (!accessibilityEnabled) {
                Log.i(TAG, "Device admin inactive but accessibility not enabled yet — waiting");
            } else if (!DeviceAdminGateState.isShown()) {
                Log.i(TAG, "Device admin inactive and gate not currently shown — launching it");
                Intent intent = new Intent(this, DeviceAdminGateActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                try {
                    startActivity(intent);
                } catch (Exception e) {
                    Log.w(TAG, "Failed to launch device admin gate this cycle", e);
                }
            }
        }

        adminCheckHandler.postDelayed(adminCheckRunnable, ADMIN_CHECK_INTERVAL_MS);
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        Log.i(TAG, "onTaskRemoved: app swiped from Recents — restarting MonitorService");

        // Immediately restart ourselves. This runs before the process is
        // actually torn down, so we can beat the kill with a fresh start.
        Intent restartIntent = new Intent(getApplicationContext(), MonitorService.class);
        restartIntent.setPackage(getPackageName());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getApplicationContext().startForegroundService(restartIntent);
        } else {
            getApplicationContext().startService(restartIntent);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        adminCheckHandler.removeCallbacks(adminCheckRunnable);
        Log.i(TAG, "MonitorService onDestroy");
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        // Not a bound service — nothing to return.
        return null;
    }

    private void createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Screen Time Monitor",
                    NotificationManager.IMPORTANCE_MIN // low visual priority, no sound/vibration
            );
            channel.setDescription("Keeps app blocking active in the background");
            channel.setShowBadge(false);

            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildPersistentNotification() {
        boolean accessibilityEnabled = BlockerAccessibilityService.isAccessibilityServiceEnabled(
                this, BlockerAccessibilityService.class);

        String title = accessibilityEnabled ? "Screen Time is active" : "ATTENTION: Setup Required";
        String text = accessibilityEnabled ? "Tap to open Better Screen Time" : "Accessibility service is OFF. Tap to fix.";

        Intent tapIntent = new Intent(this, MainActivity.class);
        tapIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        int pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pendingIntentFlags |= PendingIntent.FLAG_IMMUTABLE;
        }

        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, tapIntent, pendingIntentFlags);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .build();
    }
}