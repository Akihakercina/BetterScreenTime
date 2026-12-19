package com.example.betterscreentime;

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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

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

    private Set<String> blockedSet;       // live/current state, may include unsaved changes
    private Set<String> savedBlockedSet;
    private List<AppInfo> apps;
    private AppListAdapter adapter;
    private LinearLayout unblockPanel;
    private TextView panelTaskLabel;
    private TextView panelEquations;
    private EditText panelInputX, panelInputY, panelInputZ;
    private TextView panelFeedback;
    private Button panelSubmitButton;
    private Button panelGiveUpButton;
    private RecyclerView recycler;
    private static final int TOTAL_TASKS = 5;
    private String pendingUnblockPackage;
    private int taskIndex;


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
        unblockPanel=findViewById(R.id.taskPanel);
        panelTaskLabel=findViewById(R.id.taskLabel);
        panelInputX=findViewById(R.id.inputX);
        panelInputY=findViewById(R.id.inputY);
        panelInputZ=findViewById(R.id.inputZ);
        panelFeedback=findViewById(R.id.feedbackText);
        panelEquations=findViewById(R.id.questionText);
        panelSubmitButton=findViewById(R.id.submitButton);
        panelGiveUpButton=findViewById(R.id.giveUpButton);
        panelSubmitButton.setOnClickListener(v->checkAnswer());
        panelGiveUpButton.setOnClickListener(v->giveUpUnblockChallenge());
        unblockPanel.setVisibility(View.GONE);
        blockedSet = new HashSet<>(getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_BLOCKED, new HashSet<>()));
        savedBlockedSet = new HashSet<>(blockedSet);

        apps = loadAllInstalledApps();

        recycler = findViewById(R.id.recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new AppListAdapter(apps, blockedSet, (packageName, checked) -> {
            blockedSet.add(packageName);
        },
        this::startUnblockChallenge
        );
        recycler.setAdapter(adapter);

        Button save = findViewById(R.id.saveButton);
        save.setOnClickListener(v -> {
            saveBlockedSet();
            savedBlockedSet = new HashSet<>(blockedSet); // new baseline going forward
            finish();
        });
    }

    private void startUnblockChallenge(String packageName) {
        if (!savedBlockedSet.contains(packageName)) {
            blockedSet.remove(packageName);
            adapter.notifyDataSetChanged();
            return;
        }
        pendingUnblockPackage = packageName;
        taskIndex = 0;
        unblockPanel.setVisibility(View.VISIBLE);
        recycler.setEnabled(false);
        generateMathQuestion();
    }
    private int expectedX = 0;
    private int expectedY = 0;
    private int expectedZ = 0;
    private String task;
    private void generateMathQuestion() {

        panelTaskLabel.setText(taskIndex + 1 + "/" + TOTAL_TASKS);
        int x,y,z;
        x=(int)(Math.random()*ServiceClass.VARIABLE_MAX)+ServiceClass.VARIABLE_MIN;;
        y=(int)(Math.random()*ServiceClass.VARIABLE_MAX)+ServiceClass.VARIABLE_MIN;;
        z=(int)(Math.random()*ServiceClass.VARIABLE_MAX)+ServiceClass.VARIABLE_MIN;;
        expectedX=x;
        expectedY=y;
        expectedZ=z;
        task=ServiceClass.GenerateSystem(x,y,z);
        if (panelEquations != null) panelEquations.setText(task);
        if (panelFeedback != null) panelFeedback.setText("");
        if (panelInputX != null) panelInputX.setText("");
        if (panelInputY != null) panelInputY.setText("");
        if (panelInputZ != null) panelInputZ.setText("");
        Log.i("RESENJE",x+","+y+","+z);
    }
    private void checkAnswer() {
        if (panelInputX == null || panelInputY==null || panelInputZ==null) return;
        String sx = panelInputX.getText().toString().trim();
        String sy = panelInputY.getText().toString().trim();
        String sz = panelInputZ.getText().toString().trim();
        try {
            int vx = Integer.parseInt(sx);
            int vy = Integer.parseInt(sy);
            int vz = Integer.parseInt(sz);
            if (vx == expectedX && vy == expectedY && vz == expectedZ) {
                if (panelFeedback != null) panelFeedback.setText(R.string.correct);
                taskIndex++;

                if (taskIndex >= TOTAL_TASKS) {
                    onUnblockChallengeSolved();
                } else {
                    generateMathQuestion();
                }
            } else {
                if (panelFeedback != null) panelFeedback.setText(R.string.wrong_try_again);
            }
        } catch (NumberFormatException e) {
            if (panelFeedback != null) panelFeedback.setText(R.string.number_error);
        }
    }
    private void onUnblockChallengeSolved() {
        blockedSet.remove(pendingUnblockPackage);
        // persist to SharedPreferences here

        unblockPanel.setVisibility(View.GONE);
        recycler.setEnabled(true);
        pendingUnblockPackage = null;
        adapter.notifyDataSetChanged();
    }

    private void giveUpUnblockChallenge() {
        // checkedSet was never touched, so nothing to undo — just hide the panel
        // and let the row re-bind to its (still-checked) true state.
        unblockPanel.setVisibility(View.GONE);
        recycler.setEnabled(true);
        pendingUnblockPackage = null;
        adapter.notifyDataSetChanged();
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
                    //showEnableAccessibilityDialog(this);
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


    private static final Set<String> ALLOWED_SYSTEM_PACKAGES = new HashSet<>();
    static {
        ALLOWED_SYSTEM_PACKAGES.add("com.google.android.youtube");
        ALLOWED_SYSTEM_PACKAGES.add("com.google.android.apps.youtube.music");
    }
    private List<AppInfo> loadAllInstalledApps() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> appsInfo = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        List<AppInfo> list = new ArrayList<>();
        for (ApplicationInfo ai : appsInfo) {
            if (ai.packageName.equals(getPackageName())) continue;

            Intent launchIntent = pm.getLaunchIntentForPackage(ai.packageName);
            if (launchIntent == null) continue;

            boolean isSystemApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (isSystemApp && !ALLOWED_SYSTEM_PACKAGES.contains(ai.packageName)) {
                continue;
            }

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
