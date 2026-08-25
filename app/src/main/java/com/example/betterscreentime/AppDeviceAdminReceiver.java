package com.example.betterscreentime;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class AppDeviceAdminReceiver extends DeviceAdminReceiver {
    private static final String TAG = "AppDeviceAdminReceiver";

    @Override
    public void onEnabled(Context context, Intent intent) {
        super.onEnabled(context, intent);
        Log.i(TAG, "Device admin enabled");
    }

    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        return "Disabling this will allow the app to be uninstalled, removing all screen time restrictions. Are you sure?";
    }

    @Override
    public void onDisabled(Context context, Intent intent) {
        super.onDisabled(context, intent);
        Log.w(TAG, "Device admin disabled — launching gate immediately");

        boolean accessibilityEnabled = BlockerAccessibilityService.isAccessibilityServiceEnabled(
                context, BlockerAccessibilityService.class);

        if (accessibilityEnabled && !DeviceAdminGateState.isShown()) {
            Intent gateIntent = new Intent(context, DeviceAdminGateActivity.class);
            gateIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            context.startActivity(gateIntent);
        } else if (!accessibilityEnabled) {
            Log.i(TAG, "Accessibility not enabled — deferring to MonitorService's next check");
        }
    }
}