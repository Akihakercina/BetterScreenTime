package com.example.betterscreentime;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;

public class AdminSetupActivity extends AppCompatActivity {
    private static final String TAG = "AdminSetup";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(this, MyDeviceAdminReceiver.class);

        if (dpm != null && dpm.isDeviceOwnerApp(getPackageName())) {
            try {
                dpm.setLockTaskPackages(admin, new String[]{getPackageName()});
                Log.i(TAG, "Whitelisted for lock task: " + getPackageName());
            } catch (Exception e) {
                Log.e(TAG, "Failed to setLockTaskPackages", e);
            }
        } else {
            Log.w(TAG, "Not device owner. Cannot whitelist for lock task.");
        }

        // Optionally finish this setup activity
        finish();
    }
}
