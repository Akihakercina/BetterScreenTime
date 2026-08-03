package com.example.betterscreentime;

import static com.example.betterscreentime.BlockerAccessibilityService.isAccessibilityServiceEnabled;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BlockListActivity extends AppCompatActivity {
    private static final String PREFS = "blocker_prefs";
    private static final String KEY_BLOCKED = "blocked_apps";

    private Set<String> blockedSet;
    private List<AppInfo> apps;
    private AppListAdapter adapter;
    public static boolean isAccessibilityServiceEnabled(Context context, Class<?> serviceClass) {
        final String enabledServices = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabledServices == null) return false;
        final String expected = context.getPackageName() + "/" + serviceClass.getName();
        return enabledServices.toLowerCase().contains(expected.toLowerCase());
    }
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_block_list);

        blockedSet = new HashSet<>(getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_BLOCKED, new HashSet<>()));

        apps = loadAllInstalledApps();

        RecyclerView recycler = findViewById(R.id.recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new AppListAdapter(apps, blockedSet, (packageName, checked) -> {
            if (checked) blockedSet.add(packageName);
            else blockedSet.remove(packageName);
        });
        recycler.setAdapter(adapter);

        Button save = findViewById(R.id.saveButton);
        save.setOnClickListener(v -> {
            saveBlockedSet();
            finish(); // close settings
        });
        if (!isAccessibilityServiceEnabled(this, BlockerAccessibilityService.class)) {
            //showEnableAccessibilityNotification(this);
            showEnableAccessibilityDialog(this);
        }
    }
    private void ensureAccessibilityEnabled() {
        if (isAccessibilityServiceEnabled(this, BlockerAccessibilityService.class)) return;

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Enable Accessibility")
                .setMessage("This app needs the Accessibility service enabled to detect foreground apps and show the overlay. Tap Open Settings and enable the service for BetterScreenTime.")
                .setCancelable(true)
                .setPositiveButton("Open Settings", (dialog, which) -> {
                    try {
                        Intent intent = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    } catch (Exception e) {
                        // fallback: open general settings
                        Intent intent = new Intent(android.provider.Settings.ACTION_SETTINGS);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    }
                })
                .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                .show();
    }
    private static final String CHANNEL_ID = "blocker_channel";
    private static final int NOTIF_ID = 1001;
    private void showEnableAccessibilityDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Enable Accessibility")
                .setMessage("To block apps, please enable the Accessibility service for this app.")
                .setPositiveButton("Open Settings", (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    activity.startActivity(intent);
                })
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .setCancelable(true)
                .show();
    }
    private void showEnableAccessibilityNotification(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "App blocker",
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Enable accessibility to allow app blocking");
            nm.createNotificationChannel(ch);
        }

        Intent settingsIntent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                ctx,
                0,
                settingsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0)
        );

        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Enable Accessibility")
                .setContentText("Tap to open Accessibility settings and enable the blocker service.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .addAction(new NotificationCompat.Action.Builder(
                        0,
                        "Open Accessibility Settings",
                        pendingIntent
                ).build());

        nm.notify(NOTIF_ID, b.build());
    }
    private List<AppInfo> loadAllInstalledApps() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> appsInfo = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        List<AppInfo> list = new ArrayList<>();
        for (ApplicationInfo ai : appsInfo) {
            // Skip your own app if you want
            if (ai.packageName.equals(getPackageName())) continue;
            boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (isSystem) continue;
            String label = ai.loadLabel(pm).toString();
            Drawable icon = ai.loadIcon(pm);
            list.add(new AppInfo(label, ai.packageName, icon));
        }
        Collections.sort(list, Comparator.comparing(a -> a.label.toLowerCase()));
        return list;
    }


    private void saveBlockedSet() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(KEY_BLOCKED, blockedSet)
                .apply();
    }

    // Optional helper to open this settings screen from elsewhere
    public static void open(Context ctx) {
        Intent i = new Intent(ctx, BlockListActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
    }
}
