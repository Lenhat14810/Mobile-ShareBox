package com.example.shareboxapp.ui.notifications;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import com.example.shareboxapp.MainActivity;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Notice;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Inbox;

import java.util.HashSet;
import java.util.Set;

/** One baseline per authenticated ViewModel session. All calls run on the main thread. */
public final class ShareBoxSystemNotifier {
    private static final String CHANNEL = "sharebox_activity";
    private static final String PREFIX = "com.example.shareboxapp.NOTICE.";
    private final Set<String> seen = new HashSet<>();
    private final Set<String> posted = new HashSet<>();
    private boolean initialized;

    public static String consume(Intent intent) {
        String action = intent.getAction();
        if (action == null || !action.startsWith(PREFIX)) return null;
        intent.setAction(null);
        return action.substring(PREFIX.length());
    }

    public void clear(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (String id : posted) manager.cancel(id, 0);
        posted.clear();
        seen.clear();
        initialized = false;
    }

    public void sync(Context context, Inbox inbox) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                context.getString(R.string.sb_sys_channel), NotificationManager.IMPORTANCE_DEFAULT));
        boolean baseline = !initialized;
        initialized = true;
        for (Notice notice : inbox.notices) {
            String id = inbox.noticeIds.get(notice.id);
            if (id == null) continue;
            boolean fresh = seen.add(id);
            if (notice.read) {
                if (posted.remove(id)) manager.cancel(id, 0);
                continue;
            }
            if (baseline || !fresh || notice.target == 0) continue;
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) continue;
            if (!manager.areNotificationsEnabled()) continue;

            // Never trust a local navigation integer supplied by an exported activity intent.
            Intent open = new Intent(context, MainActivity.class).setAction(PREFIX + id)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent tap = PendingIntent.getActivity(context, 0, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.sb_ic_bell)
                    .setContentTitle(notice.title)
                    .setContentText(notice.body)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setPublicVersion(new Notification.Builder(context, CHANNEL)
                            .setSmallIcon(R.drawable.sb_ic_bell)
                            .setContentTitle(context.getString(R.string.app_name))
                            .setContentText(context.getString(R.string.sb_sys_private)).build())
                    .setContentIntent(tap).setOnlyAlertOnce(true).setAutoCancel(true);
            try {
                manager.notify(id, 0, builder.build());
                posted.add(id);
            } catch (SecurityException denied) {
                // Permission can be revoked between the check and the binder call.
            }
        }
    }
}
