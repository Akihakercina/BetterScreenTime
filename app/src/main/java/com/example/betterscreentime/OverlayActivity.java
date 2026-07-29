package com.example.betterscreentime;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowManager;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

public class OverlayActivity extends AppCompatActivity {
    private static final String TAG = "OverlayActivity";
    public static final String ACTION_OVERLAY_DISMISSED = "com.example.betterscreentime.ACTION_OVERLAY_DISMISSED";

    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private boolean answeredCorrectly = false;
    private String targetPkg;

    // UI
    private TextView questionText;
    private EditText answerInput;
    private TextView feedbackText;
    private Button submitButton;
    private Button skipButton;
    // Challenge state
    private int expectedAnswer = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);

        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        setFinishOnTouchOutside(false);

        setContentView(R.layout.activity_overlay);

        targetPkg = getIntent() != null ? getIntent().getStringExtra("target_pkg") : null;
        answeredCorrectly = false;

        OnBackPressedCallback callback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // blocked while overlay is active
                Log.i(TAG, "Back pressed but blocked (answeredCorrectly=" + answeredCorrectly + ")");
            }
        };
        getOnBackPressedDispatcher().addCallback(this, callback);

        questionText = findViewById(R.id.questionText);
        answerInput = findViewById(R.id.answerInput);
        feedbackText = findViewById(R.id.feedbackText);
        submitButton = findViewById(R.id.submitButton);
        skipButton = findViewById(R.id.btn_skip);

        if (submitButton == null || answerInput == null || questionText == null) {
            Log.e(TAG, "One or more views are null — check activity_overlay.xml ids");
        }

        submitButton.setOnClickListener(v -> checkAnswer());
        skipButton.setOnClickListener(v -> onSkipClicked());
        answerInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                checkAnswer();
                return true;
            }
            return false;
        });

        // Consume touches on root and call performClick for accessibility
        View root = findViewById(R.id.overlay_root);
        if (root != null) {
            root.setClickable(true);
            root.setOnTouchListener(new View.OnTouchListener() {
                private float downX, downY;
                private static final int CLICK_THRESHOLD = 20;
                @Override
                public boolean onTouch(View v, MotionEvent ev) {
                    switch (ev.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downX = ev.getX();
                            downY = ev.getY();
                            return true;
                        case MotionEvent.ACTION_UP:
                            float dx = Math.abs(ev.getX() - downX);
                            float dy = Math.abs(ev.getY() - downY);
                            if (dx < CLICK_THRESHOLD && dy < CLICK_THRESHOLD) {
                                v.performClick();
                            }
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                            return true;
                        default:
                            return true;
                    }
                }
            });
        } else {
            Log.e(TAG, "overlay_root is null — check layout file and id");
        }

        // Generate question after UI exists
        generateMathQuestion();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Try to start lock task (screen pinning / kiosk). This will succeed only if app is whitelisted or device owner.
        try {
            startLockTask();
            Log.i(TAG, "startLockTask() called");
        } catch (Exception e) {
            Log.w(TAG, "startLockTask failed (not device owner or not whitelisted)", e);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        Log.i(TAG, "onPause; answeredCorrectly=" + answeredCorrectly);
        uiHandler.removeCallbacks(bringBackRunnable);
        if (!answeredCorrectly) {
            uiHandler.postDelayed(bringBackRunnable, 150);
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        Log.i(TAG, "onUserLeaveHint; answeredCorrectly=" + answeredCorrectly);
        uiHandler.removeCallbacks(bringBackRunnable);
        if (!answeredCorrectly) {
            uiHandler.postDelayed(bringBackRunnable, 150);
        }
    }

    private static final String PREFS = "blocker_prefs";
    private static final String KEY_PENDING_CLOSE_PKG = "pending_close_pkg";
    private static final String ACTION_CLOSE_BLOCKED = "com.example.betterscreentime.ACTION_CLOSE_BLOCKED";
    private static final String EXTRA_TARGET_PKG = "target_pkg";
    private void onSkipClicked() {
        Log.i(TAG, "Skip clicked for " + targetPkg);
        long now = System.currentTimeMillis();

        // record dismissal in-memory and persist (same as before)
        try { OverlayState.recordDismissInMemory(targetPkg, now); } catch (Exception ignored) {}
        getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong("dismiss_ts_" + targetPkg, now).apply();

        // Broadcast dismissal so service updates state immediately
        Intent dismissed = new Intent(ACTION_OVERLAY_DISMISSED);
        dismissed.putExtra("target_pkg", targetPkg);
        dismissed.setPackage(getPackageName());
        sendBroadcast(dismissed);

        // Check keyguard state
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        boolean locked = false;
        if (km != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                locked = km.isDeviceLocked(); // true if device is locked (secure)
            } else {
                locked = km.isKeyguardLocked();
            }
        }

        if (locked) {
            // Persist pending close so service can pick it up after unlock
            getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_PENDING_CLOSE_PKG, targetPkg).apply();

            // Also send the close broadcast (service will detect lock and defer)
            Intent close = new Intent(ACTION_CLOSE_BLOCKED);
            close.putExtra(EXTRA_TARGET_PKG, targetPkg);
            close.setPackage(getPackageName());
            sendBroadcast(close);

            Log.i(TAG, "Device locked — queued pending close for " + targetPkg);
        } else {
            // Device unlocked — request immediate close
            Intent close = new Intent(ACTION_CLOSE_BLOCKED);
            close.putExtra(EXTRA_TARGET_PKG, targetPkg);
            close.setPackage(getPackageName());
            sendBroadcast(close);
        }

        // Unpin and finish overlay
        try { stopLockTask(); } catch (Exception ignored) {}
        OverlayState.setShown(false);
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        OverlayState.setShown(false);
        Log.i(TAG, "onDestroy cleared OverlayState; answeredCorrectly=" + answeredCorrectly);
    }

    @Override
    public void finish() {
        if (!answeredCorrectly) {
            Log.i(TAG, "finish() blocked because challenge not answered");
            return;
        }
        // stop lock task if active
        try {
            stopLockTask();
            Log.i(TAG, "stopLockTask() called");
        } catch (Exception ignored) {}
        super.finish();
    }

    // Called when user gives correct answer
    private final Runnable bringBackRunnable = this::bringToFrontIfNeeded;

    private void onCorrectAnswer() {
        Log.i(TAG, "onCorrectAnswer for " + targetPkg);

        long now = System.currentTimeMillis();

        answeredCorrectly = true;
        uiHandler.removeCallbacks(bringBackRunnable);

        OverlayState.recordDismissInMemory(targetPkg, now);

        android.content.SharedPreferences prefs = getApplicationContext()
                .getSharedPreferences("blocker_prefs", Context.MODE_PRIVATE);
        prefs.edit().putLong("dismiss_ts_" + targetPkg, now).apply();

        OverlayState.setShown(false);
        Intent i = new Intent("com.example.betterscreentime.ACTION_OVERLAY_DISMISSED");
        i.putExtra("target_pkg", targetPkg);
        sendBroadcast(i);

        /*KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (km != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override
                public void onDismissSucceeded() {
                    Log.i(TAG, "Keyguard dismissed successfully");
                    launchTargetAndFinish();
                }
                @Override
                public void onDismissError() {
                    Log.w(TAG, "Keyguard dismiss error");
                    launchTargetAndFinish();
                }
            });
        } else {
            // legacy path or no keyguard API available
            launchTargetAndFinish();
        }*/
        launchTargetAndFinish();
    }

    private void launchTargetAndFinish() {

        try {
            PackageManager pm = getPackageManager();
            Intent launch = pm.getLaunchIntentForPackage(targetPkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(launch);
                Log.i(TAG, "Launched target app: " + targetPkg);
            } else {
                Log.w(TAG, "No launch intent for " + targetPkg);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch target app", e);
        }

        try {
            stopLockTask();
            Log.i(TAG, "stopLockTask called");
        } catch (Exception e) {
            Log.w(TAG, "stopLockTask failed or not active", e);
        }

        OverlayState.setShown(false);
        finish();
    }

    // Bring overlay back to front (best-effort fallback)
    private void bringToFrontIfNeeded() {
        if (answeredCorrectly) return;
        if (OverlayState.isShown()) {
            Log.i(TAG, "bringToFrontIfNeeded: overlay already shown, skipping relaunch");
            return;
        }
        Log.i(TAG, "bringToFrontIfNeeded: relaunching overlay");
        try {
            Intent intent = new Intent(this, OverlayActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            intent.putExtra("target_pkg", targetPkg);
            startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to bring overlay to front", e);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Keep immersive UI
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN);

        // Attempt to pin the activity (safe to call even if already pinned)
        try {
            startLockTask();
            Log.i(TAG, "startLockTask called to re-pin");
        } catch (Exception e) {
            Log.w(TAG, "startLockTask failed", e);
        }
    }

    // --- Example simple challenge logic (replace with your real logic) ---
    private void generateMathQuestion() {
        int a = 2 + (int)(Math.random() * 8);
        int b = 1 + (int)(Math.random() * 8);
        expectedAnswer = a + b;
        if (questionText != null) questionText.setText("What is " + a + " + " + b + " ?");
        if (feedbackText != null) feedbackText.setText("");
        if (answerInput != null) answerInput.setText("");
    }

    private void checkAnswer() {
        if (answerInput == null) return;
        String s = answerInput.getText().toString().trim();
        try {
            int v = Integer.parseInt(s);
            if (v == expectedAnswer) {
                if (feedbackText != null) feedbackText.setText("Correct");
                onCorrectAnswer();
            } else {
                if (feedbackText != null) feedbackText.setText("Wrong, try again");
            }
        } catch (NumberFormatException e) {
            if (feedbackText != null) feedbackText.setText("Enter a number");
        }
    }
}
