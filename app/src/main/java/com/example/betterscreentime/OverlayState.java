package com.example.betterscreentime;

public final class OverlayState {
    private static volatile boolean shown = false;
    public static boolean isShown() { return shown; }
    public static void setShown(boolean v) { shown = v; }
}
