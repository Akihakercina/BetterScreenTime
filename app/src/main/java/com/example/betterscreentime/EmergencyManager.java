package com.example.betterscreentime;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;

public final class EmergencyManager {
    public static final long DAILY_LIMIT_MS = 5 * 60_000L;   // per app, per day
    public static final long SESSION_MS = 60_000L;
    private static final String PREFS = "emergency_prefs";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String usedKey(String pkg) {
        return "used:" + pkg;
    }

    private static void rollover(Context c) {
        String today = LocalDate.now().toString();
        if (!today.equals(prefs(c).getString("day", ""))) {
            prefs(c).edit().clear().putString("day", today).apply();
        }
    }

    // Time the budget clock has been running (never counts past the session end)
    private static long running(SharedPreferences p) {
        long since = p.getLong("fgSince", 0L);
        if (since <= 0L) return 0L;
        long end = p.getLong("sessionEnd", 0L);
        long now = System.currentTimeMillis();
        long upTo = end > 0L ? Math.min(now, end) : now;
        return Math.max(0L, upTo - since);
    }

    public static boolean isRunning(Context c) {
        return prefs(c).getLong("fgSince", 0L) > 0L;
    }

    /** Budget left today for this app (only goes down while its budget clock runs). */
    public static long getRemainingMs(Context c, String pkg) {
        rollover(c);
        if (pkg == null) return 0L;
        SharedPreferences p = prefs(c);
        long live = pkg.equals(p.getString("pkg", null)) ? running(p) : 0L;
        return Math.max(0L, DAILY_LIMIT_MS - p.getLong(usedKey(pkg), 0L) - live);
    }

    /** Real time left in the current 60-second session. */
    public static long getSessionLeftMs(Context c) {
        rollover(c);
        SharedPreferences p = prefs(c);
        if (p.getString("pkg", null) == null) return 0L;
        return Math.max(0L, p.getLong("sessionEnd", 0L) - System.currentTimeMillis());
    }

    /** Starts a session for pkg. Returns the time granted (0 = nothing left for this app today). */
    public static long start(Context c, String pkg) {
        pause(c);
        long grant = Math.min(SESSION_MS, getRemainingMs(c, pkg));
        if (grant <= 0L) return 0L;
        prefs(c).edit()
                .putString("pkg", pkg)
                .putLong("sessionEnd", System.currentTimeMillis() + SESSION_MS)
                .putLong("fgSince", 0L)
                .apply();
        return grant;
    }

    /** Stops the budget clock and charges the elapsed time to the session app. */
    public static void pause(Context c) {
        rollover(c);
        SharedPreferences p = prefs(c);
        String pkg = p.getString("pkg", null);
        if (pkg == null || p.getLong("fgSince", 0L) <= 0L) return;
        long used = Math.min(DAILY_LIMIT_MS, p.getLong(usedKey(pkg), 0L) + running(p));
        p.edit().putLong(usedKey(pkg), used).putLong("fgSince", 0L).apply();
    }

    /** Starts the budget clock if a session is running and its app has budget left. */
    public static void resume(Context c) {
        SharedPreferences p = prefs(c);
        String pkg = p.getString("pkg", null);
        if (pkg == null || p.getLong("fgSince", 0L) > 0L) return;
        if (getSessionLeftMs(c) <= 0L || getRemainingMs(c, pkg) <= 0L) return;
        p.edit().putLong("fgSince", System.currentTimeMillis()).apply();
    }

    public static boolean isActive(Context c, String pkg) {
        return pkg != null && pkg.equals(getSessionPkg(c))
                && getSessionLeftMs(c) > 0L && getRemainingMs(c, pkg) > 0L;
    }

    public static String getSessionPkg(Context c) {
        return prefs(c).getString("pkg", null);
    }

    public static void endSession(Context c) {
        pause(c);
        prefs(c).edit().remove("pkg").remove("sessionEnd").remove("fgSince").apply();
    }

    public static String format(long ms) {
        long s = (ms + 999) / 1000;
        if (s>0)
            if (s%60==0)
                return s/60+" minutes left";
            else
                if (s>60)
                    return s/60+" minutes and "+s%60+" seconds left";
                else
                    return s%60+" seconds left";
        else
            return "No emergency time left";
    }
}