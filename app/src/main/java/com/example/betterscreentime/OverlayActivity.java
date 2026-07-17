package com.example.betterscreentime; // use your package

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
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
    private int correctAnswer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_overlay);
        targetPkg = getIntent().getStringExtra("target_pkg");
        setFinishOnTouchOutside(false);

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
        Log.i("Tacan odgovor je dat","Odgovor");
        // Preferred: simply finish() so the blocked app underneath is revealed
        Log.i("Bice finish","Finish");
        finish();
        uiHandler.postDelayed(() -> OverlayState.setShown(false), 300);

        // Optional fallback: explicitly relaunch the target app if the system doesn't restore it.
        if (targetPkg != null && !targetPkg.isEmpty()) {
            uiHandler.postDelayed(() -> {
                try {
                    PackageManager pm = getPackageManager();
                    Intent launch = pm.getLaunchIntentForPackage(targetPkg);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                        startActivity(launch);
                        Log.i("OverlayActivity", "Explicitly relaunched target app: " + targetPkg);
                    } else {
                        Log.w("OverlayActivity", "No launch intent for target package: " + targetPkg);
                    }
                } catch (Exception e) {
                    Log.e("OverlayActivity", "Failed to relaunch target app: " + targetPkg, e);
                }
            }, 350); // slightly after clearing the flag
        }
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

}
