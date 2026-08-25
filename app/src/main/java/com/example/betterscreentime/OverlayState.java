package com.example.betterscreentime;

import java.util.concurrent.atomic.AtomicBoolean;

public final class OverlayState {
    private static final AtomicBoolean shown = new AtomicBoolean(false);

    private OverlayState() {}

    public static void setShown(boolean v) {
        shown.set(v);
    }

    public static boolean isShown() {
        return shown.get();
    }

}
