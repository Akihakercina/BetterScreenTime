package com.example.betterscreentime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BlockListActivity extends AppCompatActivity {
    private static final String TAG = "BlockListActivity";

    private static final String PREFS = "blocker_prefs";
    private static final String KEY_BLOCKED = "blocked_apps";

    // Permission prompt cooldown (ms) and debounce delay (ms)
    private static final long PROMPT_COOLDOWN_MS = 10_000L;
    private static final long CHECK_DELAY_MS = 300L;

    // Pref key used to mark that we opened Accessibility Settings and are awaiting user action
    private static final String KEY_AWAITING_A11Y = "awaiting_a11y_enable";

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
            finish();
        });

        // No immediate prompt here; permission check is handled in onResume with debounce/guards.
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent); // ensure onResume sees latest extras
        Log.i(TAG, "onNewIntent extras=" + (intent == null ? "null" : intent.getExtras()));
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
    @Override
    protected void onResume() {
        super.onResume();

        // Keep UI stable
        ensureAccessibilityEnabled();
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN);

        // If this launch was triggered by the AccessibilityService repin attempt, skip permission prompt
        boolean repin = getIntent() != null && getIntent().getBooleanExtra("repin_attempt", false);
        Log.i(TAG, "onResume repin=" + repin);

        if (repin) {
            // Clear the extra so subsequent resumes behave normally
            if (getIntent() != null) getIntent().removeExtra("repin_attempt");
            Log.i(TAG, "Repin launch — skipping accessibility prompt");
            return;
        }

        // Debounced check: give the service time to reconnect
        Handler h = new Handler(Looper.getMainLooper());
        Runnable checkRunnable = () -> {
            boolean enabled = BlockerAccessibilityService.isAccessibilityServiceEnabled(this, BlockerAccessibilityService.class);
            Log.i(TAG, "Accessibility enabled check result: " + enabled);

            // If we previously opened Settings and are awaiting the user, handle that case specially
            boolean awaiting = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_AWAITING_A11Y, false);
            if (awaiting) {
                if (enabled) {
                    // User enabled the service — clear awaiting flag and continue without prompting
                    Log.i(TAG, "User enabled Accessibility after returning from Settings; clearing awaiting flag.");
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_AWAITING_A11Y, false).apply();
                    return;
                } else {
                    // Still awaiting but not enabled yet — do not auto-open Settings
                    Log.i(TAG, "Returned from Settings but Accessibility still not enabled; will not auto-open Settings.");
                    return;
                }
            }

            if (!enabled) {
                long last = getSharedPreferences(PREFS, MODE_PRIVATE).getLong("last_a11y_prompt", 0L);
                long now = System.currentTimeMillis();
                if (now - last > PROMPT_COOLDOWN_MS) {
                    Log.i(TAG, "Accessibility not enabled — showing enable dialog");
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putLong("last_a11y_prompt", now).apply();
                    showEnableAccessibilityDialog(this);
                } else {
                    Log.i(TAG, "Skipping accessibility prompt due to cooldown");
                }
            } else {
                Log.i(TAG, "Accessibility service enabled — continuing normal flow");
            }
        };

        h.removeCallbacks(checkRunnable);
        h.postDelayed(checkRunnable, CHECK_DELAY_MS);
    }

    private void showEnableAccessibilityDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Enable Accessibility")
                .setMessage("To block apps, please enable the Accessibility service for this app.")
                .setPositiveButton("Open Settings", (dialog, which) -> {
                    // Mark that we opened Settings and are awaiting the user to enable the service.
                    getSharedPreferences(PREFS, MODE_PRIVATE)
                            .edit()
                            .putBoolean(KEY_AWAITING_A11Y, true)
                            .putLong(KEY_AWAITING_A11Y + "_ts", System.currentTimeMillis())
                            .apply();

                    Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(intent);
                })
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .setCancelable(true)
                .show();
    }


    private List<AppInfo> loadAllInstalledApps() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> appsInfo = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        List<AppInfo> list = new ArrayList<>();
        for (ApplicationInfo ai : appsInfo) {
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
}
