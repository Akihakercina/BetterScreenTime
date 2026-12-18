package com.example.betterscreentime;

import android.annotation.SuppressLint;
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
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private boolean answeredCorrectly = false;
    private boolean gaveUp = false; // NEW: authorizes closing without a correct answer
    private String targetPkg;

    // UI
    private TextView questionText;
    private EditText inputX;
    private EditText inputY;
    private EditText inputZ;
    private TextView feedbackText;
    private TextView taskLabel;
    private Button submitButton;
    private Button giveUpButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Request no title BEFORE setContentView
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);

        // Fullscreen flags
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // Prevent finishing by outside touch
        setFinishOnTouchOutside(false);

        // Inflate layout
        setContentView(R.layout.activity_overlay);

        // Read extras
        targetPkg = getIntent().getStringExtra("target_pkg");

        // Disable Back while overlay active
        OnBackPressedCallback callback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // blocked while overlay is active
                Log.i(TAG, "Back pressed but blocked (answeredCorrectly=" + answeredCorrectly
                        + ", gaveUp=" + gaveUp + ")");
            }
        };
        getOnBackPressedDispatcher().addCallback(this, callback);

        // Wire UI (ensure IDs match activity_overlay.xml)
        questionText = findViewById(R.id.questionText);
        inputX = findViewById(R.id.inputX);
        inputY = findViewById(R.id.inputY);
        inputZ = findViewById(R.id.inputZ);
        feedbackText = findViewById(R.id.feedbackText);
        submitButton = findViewById(R.id.submitButton);
        giveUpButton = findViewById(R.id.giveUpButton);
        taskLabel = findViewById(R.id.taskLabel2);

        if (submitButton == null || inputX == null || inputY == null || inputZ == null || questionText == null) {
            Log.e(TAG, "One or more views are null — check activity_overlay.xml ids");
        }

        submitButton.setOnClickListener(v -> checkAnswer());
        giveUpButton.setOnClickListener(v -> giveUp());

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
        Log.i(TAG, "onPause; answeredCorrectly=" + answeredCorrectly + ", gaveUp=" + gaveUp);
        if (!answeredCorrectly && !gaveUp) {
            uiHandler.removeCallbacks(bringBackRunnable);
            uiHandler.postDelayed(bringBackRunnable, 150);
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        Log.i(TAG, "onUserLeaveHint; answeredCorrectly=" + answeredCorrectly + ", gaveUp=" + gaveUp);
        if (!answeredCorrectly && !gaveUp) {
            uiHandler.removeCallbacks(bringBackRunnable);
            uiHandler.postDelayed(bringBackRunnable, 150);
        }
    }

    private void giveUp() {
        Log.i(TAG, "User gave up on challenge for " + targetPkg);

        // 1) mark as authorized to close, and cancel any pending re-pin/relaunch
        gaveUp = true;
        uiHandler.removeCallbacks(bringBackRunnable);

        // 2) clear overlay-shown state immediately
        OverlayState.setShown(false);

        // 3) unpin (safe even if not currently pinned)
        try {
            stopLockTask();
            Log.i(TAG, "stopLockTask called from giveUp");
        } catch (Exception e) {
            Log.w(TAG, "stopLockTask failed on giveUp", e);
        }

        // 4) Android won't let us force-close another app's activity, so instead we
        //    send the user to the home screen, which removes the target app from
        //    the foreground — the practical equivalent for this use case.
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch home screen from giveUp", e);
        }

        // 5) close the overlay
        finish();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // If we are stopped, we are no longer "shown" on screen.
        // This helps prevent the background service from getting stuck.
        if (!answeredCorrectly && !gaveUp) {
            OverlayState.setShown(false);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        OverlayState.setShown(false);
        Log.i(TAG, "onDestroy cleared OverlayState; answeredCorrectly=" + answeredCorrectly
                + ", gaveUp=" + gaveUp);
    }

    @Override
    public void finish() {
        if (!answeredCorrectly && !gaveUp) {
            Log.i(TAG, "finish() blocked because challenge not answered and user didn't give up");
            return;
        }

        try {
            stopLockTask();
        } catch (Exception ignored) {
        }

        super.finish();
    }

    // Called when user gives correct answer
    private final Runnable bringBackRunnable = this::bringToFrontIfNeeded;

    private void onCorrectAnswer() {
        Log.i(TAG, "onCorrectAnswer for " + targetPkg);

        // 1) mark answered and cancel pending relaunches
        answeredCorrectly = true;
        uiHandler.removeCallbacks(bringBackRunnable);

        // 2) record dismissal (cooldown)
        long now = System.currentTimeMillis();
        CooldownManager.recordDismiss(this,targetPkg, now);

        // 3) clear overlay shown state immediately
        OverlayState.setShown(false);

        // 4) try to dismiss keyguard (will prompt if secure)
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (km != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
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
                        // still try to launch app
                        launchTargetAndFinish();
                    }
                });
                // return here; launchTargetAndFinish will be called from callback
                return;
            } else {
                // legacy flags
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
            }
        }

        // 5) if no keyguard callback path, launch target and finish now
        launchTargetAndFinish();
    }

    private void launchTargetAndFinish() {
        // 6) attempt to bring the target app to foreground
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

        // 7) stop lock task if active (safe to call)
        try {
            stopLockTask();
            Log.i(TAG, "stopLockTask called");
        } catch (Exception e) {
            Log.w(TAG, "stopLockTask failed or not active", e);
        }

        // 8) final cleanup and finish
        OverlayState.setShown(false);
        finish();
    }

    // Bring overlay back to front (best-effort fallback)
    private void bringToFrontIfNeeded() {
        if (answeredCorrectly || gaveUp)
            return;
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

        // Attempt to pin the activity (safe to call even if already pinned).
        // Skip if the user has already given up or answered — avoids re-pinning
        // during the brief window while finish()/home-intent are taking effect.
        if (!answeredCorrectly && !gaveUp) {
            try {
                startLockTask();
                Log.i(TAG, "startLockTask called to re-pin");
            } catch (Exception e) {
                Log.w(TAG, "startLockTask failed", e);
            }
        }
    }



    private int expectedX = 0;
    private int expectedY = 0;
    private int expectedZ = 0;
    private int taskIndex=0;
    public static int TOTAL_TASKS;
    private String task;
    @SuppressLint("NewApi")
    private void generateMathQuestion() {
        task="";
        if (TOTAL_TASKS==1)
            taskLabel.setVisibility(View.GONE);
        taskLabel.setText(taskIndex + 1 + "/" + TOTAL_TASKS);
        int x,y,z;
        int x1,x2,x3;
        int y1,y2,y3;
        int z1,z2,z3;
        x=(int)(Math.random()*10)-5;
        y=(int)(Math.random()*10)-5;
        z=(int)(Math.random()*10)-5;
        expectedX=x;
        expectedY=y;
        expectedZ=z;
        x1=(int)(Math.random()*10)-5;
        if (x1==1) task+="x";
        else if (x1==-1) task+="-x";
        else if (x1*x !=0) task+=x1+"x";
        y1=(int)(Math.random()*10)-5;
        if (y1==1) {
            if (x * x1 == 0) task += "y";
            else task += "+y";
        }
        else if (y1==-1) task+="-y";
        else if (y1>0) {
            if (x * x1 == 0) task += y1 + "y";
            else task += "+" + y1 + "y";
        }
        else if (y1<0) task+=y1+"y";
        z1=(int)(Math.random()*10)-5;
        if (z1==1) {
            if (x1 * x == 0 && y * y1 == 0) task += "z";
            else task += "+z";
        }
        else if (z1==-1) task+="-z";
        else if (z1>0) {
            if (x1 * x == 0 && y * y1 == 0) task += z1 + "z";
            else task += "+" + z1 + "z";
        }
        else if (z1<0) task+=z1+"z";
        int rez1=x1*x+y1*y+z1*z;
        task+="="+rez1+"\n";
        x2=(int)(Math.random()*10)-5;
        if (x2==1) task+="x";
        else if (x2==-1) task+="-x";
        else if (x2*x !=0)  task+=x2+"x";
        y2=(int)(Math.random()*10)-5;
        if (y2==1) {
            if (x * x2 == 0) task += "y";
            else task += "+y";
        }
        else if (y2==-1) task+="-y";
        else if (y2>0) {
            if (x2 * x == 0) task += y2 + "y";
            else task += "+" + y2 + "y";
        }
        else if (y2<0) task+=y2+"y";
        z2=(int)(Math.random()*10)-5;
        if (z2==1) {
            if (x2 * x == 0 && y * y2 == 0) task += "z";
            else task += "+z";
        }
        else if (z2==-1) task+="-z";
        else if (z2>0) {
            if (x2 * x == 0 && y * y2 == 0) task += z2 + "z";
            else task += "+" + z2 + "z";
        }
        else if (z2<0) task+=z2+"z";
        int rez2=x2*x+y2*y+z2*z;
        task+="="+rez2+"\n";
        x3=(int)(Math.random()*10)-5;
        if (x3==1) task+="x";
        else if (x3==-1) task+="-x";
        else if (x3*x !=0)task+=x3+"x";
        y3=(int)(Math.random()*10)-5;
        if (y3==1) {
            if (x * x3 == 0) task += "y";
            else task += "+y";
        }
        else if (y3==-1) task+="-y";
        else if (y3>0) {
            if (x3 * x == 0) task += y3 + "y";
            else task += "+" + y3 + "y";
        }
        else if (y3<0) task+=y3+"y";
        z3=(int)(Math.random()*10)-5;
        if (z3==1) {
            if (x3 * x == 0 && y * y3 == 0) task += "z";
            else task += "+z";
        }
        else if (z3==-1) task+="-z";
        else if (z3>0) {
            if (x3 * x == 0 && y * y3 == 0) task += z3 + "z";
            else task += "+" + z3 + "z";
        }
        else if (z3<0) task+=z3+"z";
        int rez3=x3*x+y3*y+z3*z;
        task+="="+rez3+"\n";
        if (questionText != null) questionText.setText(task);
        if (feedbackText != null) feedbackText.setText("");
        if (inputX != null) inputX.setText("");
        if (inputY != null) inputY.setText("");
        if (inputZ != null) inputZ.setText("");
        Log.i("RESENJE",x+","+y+","+z);
    }

    private void checkAnswer() {
        if (inputX == null || inputY==null || inputZ==null) return;
        String sx = inputX.getText().toString().trim();
        String sy = inputY.getText().toString().trim();
        String sz = inputZ.getText().toString().trim();
        try {
            int vx = Integer.parseInt(sx);
            int vy = Integer.parseInt(sy);
            int vz = Integer.parseInt(sz);
            if (vx == expectedX && vy == expectedY && vz == expectedZ) {
                if (feedbackText != null) feedbackText.setText(R.string.correct);
                taskIndex++;
                if (taskIndex >= TOTAL_TASKS)
                    onCorrectAnswer();
                else
                    generateMathQuestion();
            } else {
                if (feedbackText != null) feedbackText.setText(R.string.wrong_try_again);
            }
        } catch (NumberFormatException e) {
            if (feedbackText != null) feedbackText.setText(R.string.number_error);
        }
    }
}