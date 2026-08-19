package com.example.betterscreentime;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class MainActivity extends AppCompatActivity {

    private Button app_list;
    private Button focus_time;
    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    Log.i("PermisisonLauncher", "Notification permission granted");
                } else {
                    Log.w("PermisisonLauncher", "Notification permission denied — foreground notification won't show");
                    // Optional: explain to the user why this matters, e.g. via a Snackbar/dialog
                }
                // Start the service either way — it still works without the permission,
                // it just won't be able to display the persistent notification.
                startMonitorService();
            });
    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    startService(new Intent(this, BlockVpnService.class));
                } else {
                    Log.w("VPN Service", "User declined VPN permission — website blocking inactive");
                }
            });

    private void startWebsiteBlocking() {
        Intent consentIntent = VpnService.prepare(this);
        if (consentIntent != null) {
            // First time, or permission was revoked — show the system consent dialog
            vpnConsentLauncher.launch(consentIntent);
        } else {
            // Already consented previously — just start
            startService(new Intent(this, BlockVpnService.class));
        }
    }
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // API 33+
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            } else {
                startMonitorService();
            }
        } else {
            // Below API 33, POST_NOTIFICATIONS doesn't exist as a runtime permission —
            // notifications just work once the manifest permission is declared.
            startMonitorService();
        }
        startWebsiteBlocking();
        app_list=findViewById(R.id.app_list);
        focus_time=findViewById(R.id.focus_time);
        app_list.setOnClickListener(v-> startActivity(new Intent(MainActivity.this, BlockListActivity.class)));
        focus_time.setOnClickListener(v-> startActivity(new Intent(MainActivity.this, FocusTime.class)));

    }

    private void startMonitorService() {
        Intent serviceIntent = new Intent(this, MonitorService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }
}