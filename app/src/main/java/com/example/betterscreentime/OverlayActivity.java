package com.example.betterscreentime; // use your package

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import java.util.Random;

public class OverlayActivity extends AppCompatActivity {
    private TextView questionText;
    private EditText answerInput;
    private TextView feedbackText;
    private Button submitButton;
    private String targetPkg;
    private boolean answeredCorrectly = false;
    private int correctAnswer;
    private static final String TAG = "OverlayActivity";
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        // Optional: keep screen on while overlay is visible
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // Inflate your overlay layout (make it full-screen and opaque)
        setContentView(R.layout.activity_overlay);
        View root = findViewById(R.id.overlay_root);
        if (root == null) {
            Log.e(TAG, "overlay_root is null — check layout file and id");
        } else {
            root.setClickable(true);
            root.setOnClickListener(v -> v.performClick());
        }
        targetPkg = getIntent().getStringExtra("target_pkg");
        setFinishOnTouchOutside(false);
        answeredCorrectly = false;

        // Disable back button using OnBackPressedDispatcher
        OnBackPressedCallback callback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // blocked while overlay is active
            }
        };
        getOnBackPressedDispatcher().addCallback(this, callback);

        questionText = findViewById(R.id.questionText);
        answerInput = findViewById(R.id.answerInput);
        feedbackText = findViewById(R.id.feedbackText);
        submitButton = findViewById(R.id.submitButton);

        generateMathQuestion();

        // Submit on button
        submitButton.setOnClickListener(v -> checkAnswer());

        // Submit when user presses Done on keyboard
        answerInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                checkAnswer();
                return true;
            }
            return false;
        });


    }
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private void onCorrectAnswer() {
        Log.i("OverlayActivity", "onCorrectAnswer called for " + targetPkg);

        // mark and record dismissal immediately (only here)
        answeredCorrectly = true;
        long now = System.currentTimeMillis();
        CooldownManager.recordDismiss(targetPkg, now);
        Log.i("OverlayActivity", "Recorded dismissal for " + targetPkg + " at " + now);

        // finish overlay and clear shown flag after a short delay
        finish();
        uiHandler.postDelayed(() -> {
            OverlayState.setShown(false);
            Log.i("OverlayActivity", "OverlayState cleared (delayed) at " + System.currentTimeMillis());
        }, 300);
    }
    private void generateMathQuestion() {
        Random r = new Random();
        int a = r.nextInt(9) + 1; // 1..9
        int b = r.nextInt(9) + 1;
        correctAnswer = a + b;
        questionText.setText("What is " + a + " + " + b + " ?");
        feedbackText.setText("");
        answerInput.setText("");
        answerInput.requestFocus();
    }

    private void checkAnswer() {
        String input = answerInput.getText().toString().trim();
        if (input.isEmpty()) {
            feedbackText.setText("Please enter an answer.");
            return;
        }
        try {
            int ans = Integer.parseInt(input);
            if (ans == correctAnswer) {
                onCorrectAnswer();
                //finish(); // close overlay on correct answer
            } else {
                feedbackText.setText("Incorrect. Try another one.");
                generateMathQuestion(); // new challenge
            }
        } catch (NumberFormatException e) {
            feedbackText.setText("Please enter a valid number.");
        }
    }
    @Override
    protected void onDestroy() {
        super.onDestroy();
        OverlayState.setShown(false);
    }
    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        Log.i(TAG, "onUserLeaveHint called; answeredCorrectly=" + answeredCorrectly);
        if (!answeredCorrectly) {
            // Reopen overlay quickly to prevent bypass
            uiHandler.postDelayed(this::bringToFrontIfNeeded, 150);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        Log.i(TAG, "onPause; answeredCorrectly=" + answeredCorrectly);
        if (!answeredCorrectly) {
            // If activity is being backgrounded and challenge not answered, bring it back
            uiHandler.postDelayed(this::bringToFrontIfNeeded, 150);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.i(TAG, "onResume; answeredCorrectly=" + answeredCorrectly);
    }
    @Override
    public void finish() {
        if (!answeredCorrectly) {
            Log.i(TAG, "finish() called but challenge not answered — ignoring finish");
            // Optionally flash a message to user: "You must complete the challenge"
            return;
        }
        super.finish();
    }
    private void bringToFrontIfNeeded() {
        if (answeredCorrectly) return;

        Log.i(TAG, "bringToFrontIfNeeded: attempting to bring overlay to front");
        try {
            Intent intent = new Intent(this, OverlayActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            intent.putExtra("target_pkg", targetPkg);
            startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to bring overlay to front", e);
        }
    }
}
