package com.example.betterscreentime;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Shows a sequence of 5 randomly-generated 3-variable systems of equations
 * that must ALL be solved correctly before onAllSolved runs.
 *
 * If the user cancels/dismisses the dialog at any point (back button, tapping
 * outside if enabled, or the Cancel button), nothing happens — the caller is
 * responsible for reverting any UI state (e.g. re-checking a checkbox) since
 * this dialog does not touch that itself.
 *
 * Usage:
 *   UnblockChallengeDialog.show(context, () -> {
 *       // all 5 solved — actually remove app from blocked set here
 *   }, () -> {
 *       // user gave up — revert checkbox back to checked here
 *   });
 */
public class UnblockChallengeDialog {
    private static final String TAG = "UnblockChallengeDialog";
    private static final int TOTAL_TASKS = 5;

    public interface OnResult {
        void run();
    }

    public static void show(Context context, OnResult onAllSolved, OnResult onGiveUp) {
        new Session(context, onAllSolved, onGiveUp).showCurrentTask();
    }

    /** Holds per-dialog-flow state: current task index and the active dialog/views. */
    private static class Session {
        private final Context context;
        private final OnResult onAllSolved;
        private final OnResult onGiveUp;

        private int taskIndex = 0;
        private boolean solvedAll = false; // guards onGiveUp from firing after success

        private int[][] system; // 3 equations x 4 coefficients [a,b,c,d] for a*x+b*y+c*z=d
        private int expectedX, expectedY, expectedZ;

        private EditText inputX, inputY, inputZ;
        private TextView feedbackText;
        private AlertDialog dialog;

        Session(Context context, OnResult onAllSolved, OnResult onGiveUp) {
            this.context = context;
            this.onAllSolved = onAllSolved;
            this.onGiveUp = onGiveUp;
        }

        void showCurrentTask() {
            generateSolvableSystem();

            LinearLayout layout = buildLayoutForCurrentTask();

            AlertDialog.Builder builder = new AlertDialog.Builder(context)
                    .setTitle("Solve to unblock (" + (taskIndex + 1) + "/" + TOTAL_TASKS + ")")
                    .setView(layout)
                    .setPositiveButton("Submit", null) // set below, so it doesn't auto-dismiss on wrong answer
                    .setNegativeButton("Cancel", (d, w) -> {
                        Log.i(TAG, "User cancelled unblock challenge at task " + (taskIndex + 1));
                        if (!solvedAll) onGiveUp.run();
                    })
                    .setCancelable(true)
                    .setOnCancelListener((DialogInterface d) -> {
                        // Fired on back-press / outside-tap dismiss (same as Cancel button)
                        Log.i(TAG, "Dialog cancelled (back/outside) at task " + (taskIndex + 1));
                        if (!solvedAll) onGiveUp.run();
                    });

            dialog = builder.create();
            dialog.show();

            // Override the positive button's click listener AFTER show() so we can
            // control whether the dialog dismisses (only dismiss on the final correct answer).
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> checkAnswer());
        }

        private LinearLayout buildLayoutForCurrentTask() {
            int pad = dp(20);

            LinearLayout layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(pad, pad, pad, pad);

            TextView equationsText = new TextView(context);
            equationsText.setText(formatSystem());
            equationsText.setTextSize(16);
            equationsText.setPadding(0, 0, 0, dp(16));
            layout.addView(equationsText);

            inputX = makeInput("x =");
            inputY = makeInput("y =");
            inputZ = makeInput("z =");
            layout.addView(inputX);
            layout.addView(inputY);
            layout.addView(inputZ);

            feedbackText = new TextView(context);
            feedbackText.setTextSize(14);
            feedbackText.setPadding(0, dp(12), 0, 0);
            feedbackText.setGravity(Gravity.CENTER);
            layout.addView(feedbackText);

            return layout;
        }

        private EditText makeInput(String hint) {
            EditText input = new EditText(context);
            input.setHint(hint);
            input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
            return input;
        }

        private int dp(int value) {
            float density = context.getResources().getDisplayMetrics().density;
            return Math.round(value * density);
        }

        private String formatSystem() {
            StringBuilder sb = new StringBuilder();
            for (int[] eq : system) {
                sb.append(eq[0]).append("x + ")
                        .append(eq[1]).append("y + ")
                        .append(eq[2]).append("z = ")
                        .append(eq[3]).append("\n");
            }
            return sb.toString().trim();
        }

        private void checkAnswer() {
            String sx = inputX.getText().toString().trim();
            String sy = inputY.getText().toString().trim();
            String sz = inputZ.getText().toString().trim();

            if (sx.isEmpty() || sy.isEmpty() || sz.isEmpty()) {
                feedbackText.setText("Fill in all three fields");
                return;
            }

            try {
                int x = Integer.parseInt(sx);
                int y = Integer.parseInt(sy);
                int z = Integer.parseInt(sz);

                if (x == expectedX && y == expectedY && z == expectedZ) {
                    taskIndex++;
                    if (taskIndex >= TOTAL_TASKS) {
                        solvedAll = true;
                        dialog.dismiss();
                        Log.i(TAG, "All " + TOTAL_TASKS + " tasks solved — unblocking authorized");
                        onAllSolved.run();
                    } else {
                        dialog.dismiss();
                        showCurrentTask(); // move on to next task with a fresh dialog
                    }
                } else {
                    feedbackText.setText("Not quite — try again");
                }
            } catch (NumberFormatException e) {
                feedbackText.setText("Enter whole numbers only");
            }
        }

        /**
         * Generates a random 3x3 system with a guaranteed unique integer solution,
         * by picking the solution first (x, y, z) and deriving coefficients from it.
         * This avoids generating unsolvable or fractional-answer systems.
         */
        private void generateSolvableSystem() {
            expectedX = randRange(-9, 9);
            expectedY = randRange(-9, 9);
            expectedZ = randRange(-9, 9);

            system = new int[3][4];
            for (int row = 0; row < 3; row++) {
                int a, b, c;
                // Avoid an all-zero coefficient row and keep coefficients modest.
                do {
                    a = randRange(-5, 5);
                    b = randRange(-5, 5);
                    c = randRange(-5, 5);
                } while (a == 0 && b == 0 && c == 0);

                int d = a * expectedX + b * expectedY + c * expectedZ;
                system[row][0] = a;
                system[row][1] = b;
                system[row][2] = c;
                system[row][3] = d;
            }
        }

        private int randRange(int min, int max) {
            return min + (int) (Math.random() * (max - min + 1));
        }
    }
}