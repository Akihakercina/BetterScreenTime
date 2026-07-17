package com.example.betterscreentime;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

public class BlockerService extends Service {
    public BlockerService() {
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification notification = new NotificationCompat.Builder(this, "BlockerChannel")
                .setContentTitle("Productivity Blocker")
                .setContentText("Running...")
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .build();
        startForeground(1, notification);
        return START_STICKY;
    }

    private Notification buildNotification() {
        // build and return your Notification here
        return new Notification.Builder(this, "blocker_channel")
                .setContentTitle("Blocker running")
                .setContentText("Monitoring apps")
                .build();
    }
    @Override
    public IBinder onBind(Intent intent) { return null; }
}