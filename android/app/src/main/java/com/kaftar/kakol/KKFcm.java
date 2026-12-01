package com.kaftar.kakol;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

public class KKFcm extends FirebaseMessagingService {
    @Override public void onNewToken(String t) {
        getSharedPreferences("kk", MODE_PRIVATE).edit().putString("fcm", t).apply();
    }

    @Override public void onMessageReceived(RemoteMessage m) {
        Map<String, String> d = m.getData();
        if (MainActivity.fg && !"test".equals(d.get("conv"))) return;
        String type = d.get("type");
        String title = d.get("title"), body = d.get("body");
        if (title == null) title = "کفتر کاکل به سر";
        if (body == null) body = "";
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        boolean call = "call".equals(type);
        if ("cancel".equals(type)) { nm.cancel(7001); return; }
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("msgs", "پیام‌ها", NotificationManager.IMPORTANCE_HIGH));
            NotificationChannel c = new NotificationChannel("calls", "تماس ورودی", NotificationManager.IMPORTANCE_HIGH);
            c.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
            c.enableVibration(true);
            c.setVibrationPattern(new long[]{0, 700, 500, 700, 500, 700});
            nm.createNotificationChannel(c);
        }
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, call ? 1 : 2, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, call ? "calls" : "msgs") : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.sym_action_chat).setContentTitle(title).setContentText(body)
         .setContentIntent(pi).setAutoCancel(true).setWhen(System.currentTimeMillis());
        if (call) {
            b.setCategory(Notification.CATEGORY_CALL).setFullScreenIntent(pi, true).setOngoing(true);
            if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(45000);
            nm.notify(7001, b.build());
        } else {
            String conv = d.get("conv");
            nm.notify(conv != null ? conv.hashCode() : 7002, b.build());
        }
    }
}
