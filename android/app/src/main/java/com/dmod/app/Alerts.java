package com.dmod.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.concurrent.atomic.AtomicInteger;

/** Android notifications for the mod (friend alerts and anything else mod.js wants to say). */
final class Alerts {
    private Alerts() {}

    static final String CHANNEL = "alerts";
    private static final AtomicInteger NEXT_ID = new AtomicInteger(100);

    static void createChannel(Context ctx) {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Mod alerts",
                NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Notifications sent by your mod, like friend alerts");
        ctx.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    static void show(Context ctx, String title, String body) {
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Intent open = new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(limit(title, 100))
                .setContentText(limit(body, 300))
                .setStyle(new Notification.BigTextStyle().bigText(limit(body, 300)))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();
        ctx.getSystemService(NotificationManager.class).notify(NEXT_ID.incrementAndGet(), n);
    }

    private static String limit(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
