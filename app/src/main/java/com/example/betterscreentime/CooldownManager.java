package com.example.betterscreentime;

import android.util.Log;

public final class CooldownManager {
    private static final java.util.Map<String, Long> lastDismissMs = new java.util.concurrent.ConcurrentHashMap<>();

    public static void recordDismiss(String pkg, long ts) {
        if (pkg == null) return;
        lastDismissMs.put(pkg, ts);
        Log.i("CooldownManager", "recordDismiss pkg=" + pkg + " ts=" + ts);
    }

    public static long getLastDismiss(String pkg) {
        if (pkg == null) return 0L;
        Long v = lastDismissMs.get(pkg);
        long result = v == null ? 0L : v;
        Log.i("CooldownManager", "getLastDismiss pkg=" + pkg + " -> " + result);
        return result;
    }

    // debug helper you can call from adb or temporarily from code
    public static void clearDismiss(String pkg) {
        if (pkg == null) return;
        lastDismissMs.remove(pkg);
        Log.i("CooldownManager", "clearDismiss pkg=" + pkg);
    }
}