package com.example.betterscreentime;

import android.content.Context;
import android.content.SharedPreferences;

public final class CooldownManager {
    private static final String PREFS = "blocker_prefs";
    private static final String KEY_PREFIX = "dismiss_ts_";

    private CooldownManager() {}

    public static void recordDismiss(Context ctx, String pkg, long tsMillis) {
        if (ctx == null || pkg == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_PREFIX + pkg, tsMillis)
                .apply(); // activity path can use apply()
    }

    public static long getLastDismiss(Context ctx, String pkg) {
        if (ctx == null || pkg == null) return 0L;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_PREFIX + pkg, 0L);
    }
}

