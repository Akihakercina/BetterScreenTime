package com.example.betterscreentime;

public class DeviceAdminDialogState {
    private static volatile boolean visible = false;

    public static void setVisible(boolean isVisible) {
        visible = isVisible;
    }

    public static boolean isVisible() {
        return visible;
    }
}