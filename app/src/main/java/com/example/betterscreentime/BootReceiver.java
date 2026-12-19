package com.example.betterscreentime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }

        Log.i(TAG, "Boot completed — restarting background services");

        Intent monitorIntent = new Intent(context, MonitorService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(monitorIntent);
        } else {
            context.startService(monitorIntent);
        }
        if (VpnService.prepare(context) == null) {
            Intent vpnIntent = new Intent(context, BlockVpnService.class);
            context.startService(vpnIntent);
            Log.i(TAG, "VPN consent already granted — BlockVpnService started");
        } else {
            Log.i(TAG, "VPN consent not yet granted — skipping auto-start, will prompt on next app open");
        }
        BlockVpnService.ensureStarted(context);
    }
}