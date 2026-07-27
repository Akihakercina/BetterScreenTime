package com.example.betterscreentime;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class OverlayState {
    private static final AtomicBoolean shown = new AtomicBoolean(false);
    private static final Map<String, Long> lastDismissMap = new HashMap<>();

    private OverlayState() {}

    public static void setShown(boolean v) {
        shown.set(v);
    }

    public static boolean isShown() {
        return shown.get();
    }

    public static synchronized void recordDismissInMemory(String pkg, long tsMillis) {
        if (pkg == null) return;
        lastDismissMap.put(pkg, tsMillis);
    }

    public static synchronized long getLastDismissInMemory(String pkg) {
        if (pkg == null) return 0L;
        Long v = lastDismissMap.get(pkg);
        return v == null ? 0L : v;
    }
}
