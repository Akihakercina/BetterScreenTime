package com.example.betterscreentime;

public class DeviceAdminGateState {
    private static volatile boolean shown = false;

    public static void setShown(boolean isShown) {
        shown = isShown;
    }

    public static boolean isShown() {
        return shown;
    }
}