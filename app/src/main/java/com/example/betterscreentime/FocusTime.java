package com.example.betterscreentime;

import android.app.TimePickerDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.time.Duration;
import java.time.LocalTime;
import java.util.Calendar;

public class FocusTime extends AppCompatActivity {

    private Button startTime;
    private Button endTime;
    private TextView timeSpan;
    public static LocalTime strtTime = LocalTime.of(0, 0);
    public static LocalTime enTime = LocalTime.of(22, 0);
    //Panel promene:
    private LinearLayout changePanel;
    private TextView panelTaskLabel;
    private TextView panelEquations;
    private EditText panelInputX, panelInputY, panelInputZ;
    private TextView panelFeedback;
    private Button panelSubmitButton;
    private Button panelGiveUpButton;
    private LocalTime currTime=LocalTime.of(0,0);
    private boolean isSTime;
    private static final int TOTAL_TASKS = 3;

    private Button saveButton;
    private int taskIndex;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_focus_time);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
        startTime=findViewById(R.id.startTime);
        endTime=findViewById(R.id.endTime);
        timeSpan=findViewById(R.id.timeSpan);

        changePanel=findViewById(R.id.taskPanel);
        panelTaskLabel=findViewById(R.id.taskLabel);
        panelInputX=findViewById(R.id.inputX);
        panelInputY=findViewById(R.id.inputY);
        panelInputZ=findViewById(R.id.inputZ);
        panelFeedback=findViewById(R.id.feedbackText);
        panelEquations=findViewById(R.id.questionText);
        panelSubmitButton=findViewById(R.id.submitButton);
        panelGiveUpButton=findViewById(R.id.giveUpButton);
        panelSubmitButton.setOnClickListener(v->checkAnswer());
        panelGiveUpButton.setOnClickListener(v->changePanel.setVisibility(View.GONE));
        changePanel.setVisibility(View.GONE);
        startTime.setOnClickListener(v->{
            Calendar calendar = Calendar.getInstance();
            int currentHour = calendar.get(Calendar.HOUR_OF_DAY);
            int currentMinute = calendar.get(Calendar.MINUTE);

            // Launch TimePickerDialog
            TimePickerDialog timePickerDialog = new TimePickerDialog(FocusTime.this,
                    (view, hourOfDay, minute) -> {
                        Duration duration1=Duration.between(LocalTime.of(hourOfDay,minute),enTime);
                        Duration duration2=Duration.between(strtTime,enTime);
                        if (!duration1.minus(duration2).isNegative() || !hasSavedBefore())
                        {
                            String formattedTime = String.format("%02d:%02d - %02d:%02d", hourOfDay, minute, enTime.getHour(),enTime.getMinute());
                            strtTime=LocalTime.of(hourOfDay,minute);
                            timeSpan.setText(formattedTime);
                        }
                        else
                        {
                            isSTime=true;
                            currTime=LocalTime.of(hourOfDay,minute);
                            taskIndex=0;
                            changePanel.setVisibility(View.VISIBLE);
                            generateMathQuestion();
                        }
                    }, currentHour, currentMinute, true);

            timePickerDialog.show();
        });
        endTime.setOnClickListener(v->{
            Calendar calendar = Calendar.getInstance();
            int currentHour = calendar.get(Calendar.HOUR_OF_DAY);
            int currentMinute = calendar.get(Calendar.MINUTE);

            // Launch TimePickerDialog
            TimePickerDialog timePickerDialog = new TimePickerDialog(FocusTime.this,
                    (view, hourOfDay, minute) -> {
                        Duration duration1=Duration.between(strtTime,LocalTime.of(hourOfDay,minute));
                        Duration duration2=Duration.between(strtTime,enTime);
                        if (!duration1.minus(duration2).isNegative() || !hasSavedBefore())
                        {
                            String formattedTime = String.format("%02d:%02d - %02d:%02d", strtTime.getHour(),strtTime.getMinute(), hourOfDay, minute);
                            enTime=LocalTime.of(hourOfDay,minute);
                            timeSpan.setText(formattedTime);
                        }
                        else
                        {
                            isSTime=false;
                            currTime=LocalTime.of(hourOfDay,minute);
                            taskIndex=0;
                            changePanel.setVisibility(View.VISIBLE);
                            generateMathQuestion();
                        }
                    }, currentHour, currentMinute, true);

            timePickerDialog.show();
        });
        saveButton = findViewById(R.id.saveButton);
        loadPersistedTimes();
        saveButton.setOnClickListener(v -> {
            saveTimespan();
            finish(); // or remove this if you'd rather stay on the screen after saving
        });
    }
    @Override
    protected void onResume()
    {
        super.onResume();
        timeSpan.setText(String.format("%02d:%02d - %02d:%02d",strtTime.getHour(),strtTime.getMinute(), enTime.getHour(),enTime.getMinute()));
    }
    @Override
    protected void onStart()
    {
        super.onStart();
        timeSpan.setText(String.format("%02d:%02d - %02d:%02d",strtTime.getHour(),strtTime.getMinute(), enTime.getHour(),enTime.getMinute()));
    }
    private int expectedX = 0;
    private int expectedY = 0;
    private int expectedZ = 0;
    private String task;
    private void generateMathQuestion() {
        task="";
        panelTaskLabel.setText(taskIndex + 1 + "/" + TOTAL_TASKS);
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
                    if(isSTime)
                    {
                        String formattedTime = String.format("%02d:%02d - %02d:%02d", currTime.getHour(), currTime.getMinute(), enTime.getHour(),enTime.getMinute());
                        strtTime=LocalTime.of(currTime.getHour(),currTime.getMinute());
                        timeSpan.setText(formattedTime);
                    }
                    else
                    {
                        String formattedTime = String.format("%02d:%02d - %02d:%02d", strtTime.getHour(),strtTime.getMinute(), currTime.getHour(), currTime.getMinute());
                        enTime=LocalTime.of(currTime.getHour(), currTime.getMinute());
                        timeSpan.setText(formattedTime);
                    }
                    changePanel.setVisibility(View.GONE);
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
    private void loadPersistedTimes() {
        strtTime = FocusSettings.getStartTime(this);
        enTime = FocusSettings.getEndTime(this);
    }

    private void saveTimespan() {
        FocusSettings.saveTimes(this, strtTime, enTime);
    }

    private boolean hasSavedBefore() {
        return FocusSettings.hasSavedBefore(this);
    }
}