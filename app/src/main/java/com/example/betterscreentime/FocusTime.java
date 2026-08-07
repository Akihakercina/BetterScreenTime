package com.example.betterscreentime;

import android.app.TimePickerDialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.time.LocalTime;
import java.util.Calendar;

public class FocusTime extends AppCompatActivity {

    private Button startTime;
    private Button endTime;
    private TextView timeSpan;
    public static LocalTime strtTime=LocalTime.of(0,0);
    public static LocalTime enTime=LocalTime.of(22,0);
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
        startTime.setOnClickListener(v->{
            Calendar calendar = Calendar.getInstance();
            int currentHour = calendar.get(Calendar.HOUR_OF_DAY);
            int currentMinute = calendar.get(Calendar.MINUTE);

            // Launch TimePickerDialog
            TimePickerDialog timePickerDialog = new TimePickerDialog(FocusTime.this,
                    (view, hourOfDay, minute) -> {
                        String formattedTime = String.format("%02d:%02d - %02d:%02d", hourOfDay, minute, enTime.getHour(),enTime.getMinute());
                        strtTime=LocalTime.of(hourOfDay,minute);
                        timeSpan.setText(formattedTime);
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
                        String formattedTime = String.format("%02d:%02d - %02d:%02d",strtTime.getHour(),strtTime.getMinute(), hourOfDay, minute);
                        enTime=LocalTime.of(hourOfDay,minute);
                        timeSpan.setText(formattedTime);
                    }, currentHour, currentMinute, true);

            timePickerDialog.show();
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
}