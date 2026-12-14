package com.example.betterscreentime;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalTime;

public class FocusSettings {
    private static final String PREFS_NAME = "focus_time_prefs";
    private static final String KEY_START_MINUTES = "focus_start_minutes";
    private static final String KEY_END_MINUTES = "focus_end_minutes";
    private static final String KEY_HAS_SAVED = "focus_has_saved_once";

    public static LocalTime getStartTime(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int minutes = prefs.getInt(KEY_START_MINUTES, 0); // Default 00:00
        return LocalTime.of(minutes / 60, minutes % 60);
    }

    public static LocalTime getEndTime(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int minutes = prefs.getInt(KEY_END_MINUTES, 22 * 60); // Default 22:00
        return LocalTime.of(minutes / 60, minutes % 60);
    }

    public static void saveTimes(Context context, LocalTime start, LocalTime end) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_START_MINUTES, start.getHour() * 60 + start.getMinute())
                .putInt(KEY_END_MINUTES, end.getHour() * 60 + end.getMinute())
                .putBoolean(KEY_HAS_SAVED, true)
                .apply();
    }

    public static boolean hasSavedBefore(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_HAS_SAVED, false);
    }
}
