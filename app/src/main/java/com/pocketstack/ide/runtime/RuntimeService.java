package com.pocketstack.ide.runtime;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.pocketstack.ide.R;
import com.pocketstack.ide.settings.Settings;

/**
 * Keeps the local web server alive while the app is in the background.
 *
 * <p>The runtime processes are children of this app's process, so a foreground service is what
 * stops Android from freezing or killing them when the UI goes away. It shows one ongoing
 * notification with a Stop action.
 */
public class RuntimeService extends Service {

    public static final String ACTION_START = "com.pocketstack.ide.START_RUNTIME";
    public static final String ACTION_STOP = "com.pocketstack.ide.STOP_RUNTIME";

    private static final String CHANNEL_ID = "runtime";
    private static final int NOTIFICATION_ID = 4101;

    private static boolean running;

    public static boolean isRunning() {
        return running;
    }

    public static void start(Context ctx) {
        Intent intent = new Intent(ctx, RuntimeService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent);
        } else {
            ctx.startService(intent);
        }
    }

    public static void stop(Context ctx) {
        Intent intent = new Intent(ctx, RuntimeService.class).setAction(ACTION_STOP);
        try {
            ctx.startService(intent);
        } catch (Exception ignored) {
            running = false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            RuntimeManager.get(this).stop();
            running = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                //noinspection deprecation
                stopForeground(true);
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        startForeground(NOTIFICATION_ID, buildNotification());
        return START_STICKY;
    }

    private Notification buildNotification() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Local server",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Keeps the PocketStack preview server running");
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }

        Intent stopIntent = new Intent(this, RuntimeService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent openIntent = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent openPending = openIntent == null ? null : PendingIntent.getActivity(this, 2,
                openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_play)
                .setContentTitle("Preview server running")
                .setContentText("0.0.0.0:" + Settings.apachePort(this) + " \u00B7 tap to open PocketStack")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(openPending)
                .addAction(0, "Stop server", stopPending)
                .build();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }
}
