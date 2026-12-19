package com.luisp193.cosaspendientes;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Schedules and displays audible reminder notifications inside the APK:
 * - 1 day before deadline ("¡Falta 1 día / para mañana!")
 * - On the deadline day ("¡Vence hoy!")
 * Plays the device notification sound and vibrates with high-priority heads-up display.
 */
public final class ReminderScheduler {

    public static final String CHANNEL_ID = "cosas_pendientes_sound_reminders_v1";
    public static final String EXTRA_TASK_ID = "extra_task_id";
    public static final String EXTRA_TASK_TITLE = "extra_task_title";
    public static final String EXTRA_DUE_MILLIS = "extra_due_millis";
    public static final String EXTRA_ALERT_TYPE = "extra_alert_type";

    public static final int ALERT_DAY_BEFORE = 1;
    public static final int ALERT_DUE_DAY = 2;

    private static final long[] VIBRATION_PATTERN = new long[]{0, 350, 180, 350};

    private ReminderScheduler() {}

    public static boolean hasNotificationPermission(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        if (nm.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }

        Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        AudioAttributes audioAttrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription(context.getString(R.string.notif_channel_desc));
        channel.setSound(soundUri, audioAttrs);
        channel.enableVibration(true);
        channel.setVibrationPattern(VIBRATION_PATTERN);
        channel.enableLights(true);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(channel);
    }

    public static void scheduleForTask(Context context, TaskItem task) {
        ensureChannel(context);
        cancelForTask(context, task);

        if (task.completed || !task.reminderEnabled) {
            return;
        }

        long now = System.currentTimeMillis();
        long dueAtHour = CalendarSyncHelper.computeEventStartMillis(task);
        long dayBeforeAtHour = dueAtHour - 24L * 60L * 60L * 1000L;
        long daysLeft = daysUntil(task.dueDateMillis);

        // 1. "1 día antes / para mañana" alarm
        if (dayBeforeAtHour > now) {
            scheduleAlarm(context, task, ALERT_DAY_BEFORE, dayBeforeAtHour);
        } else if (daysLeft == 1) {
            // Task is ALREADY due tomorrow and today's reminder hour passed -> alert in 8 seconds!
            scheduleAlarm(context, task, ALERT_DAY_BEFORE, now + 8_000L);
        }

        // 2. "Vence hoy" alarm on the due day
        if (dueAtHour > now) {
            scheduleAlarm(context, task, ALERT_DUE_DAY, dueAtHour);
        } else if (daysLeft == 0) {
            // Due today and chosen hour already passed -> alert in 8 seconds!
            scheduleAlarm(context, task, ALERT_DUE_DAY, now + 8_000L);
        }
    }

    public static void cancelForTask(Context context, TaskItem task) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        am.cancel(buildPendingIntent(context, task, ALERT_DAY_BEFORE));
        am.cancel(buildPendingIntent(context, task, ALERT_DUE_DAY));
    }

    public static void rescheduleAll(Context context) {
        ensureChannel(context);
        TaskStorage storage = new TaskStorage(context);
        List<TaskItem> tasks = storage.loadTasks();
        for (TaskItem task : tasks) {
            if (!task.completed && task.reminderEnabled) {
                long now = System.currentTimeMillis();
                long dueAtHour = CalendarSyncHelper.computeEventStartMillis(task);
                long dayBeforeAtHour = dueAtHour - 24L * 60L * 60L * 1000L;
                if (dayBeforeAtHour > now) {
                    scheduleAlarm(context, task, ALERT_DAY_BEFORE, dayBeforeAtHour);
                }
                if (dueAtHour > now) {
                    scheduleAlarm(context, task, ALERT_DUE_DAY, dueAtHour);
                }
            }
        }
    }

    private static void scheduleAlarm(Context context, TaskItem task, int alertType, long triggerAtMillis) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        PendingIntent pi = buildPendingIntent(context, task, alertType);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
        }
    }

    private static PendingIntent buildPendingIntent(Context context, TaskItem task, int alertType) {
        Intent intent = new Intent(context, TaskReminderReceiver.class);
        intent.putExtra(EXTRA_TASK_ID, task.id);
        intent.putExtra(EXTRA_TASK_TITLE, task.title);
        intent.putExtra(EXTRA_DUE_MILLIS, task.dueDateMillis);
        intent.putExtra(EXTRA_ALERT_TYPE, alertType);

        int reqCode = (task.id.hashCode() * 31) ^ alertType;
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, reqCode, intent, flags);
    }

    public static void showNotification(Context context, String taskId, String taskTitle, long dueMillis, int alertType) {
        ensureChannel(context);
        if (!hasNotificationPermission(context)) {
            return;
        }

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy", new Locale("es", "ES"));
        String dateStr = df.format(new Date(dueMillis));

        String notifTitle;
        String notifBody;
        if (alertType == ALERT_DAY_BEFORE) {
            notifTitle = "⏰ ¡Para mañana! Falta 1 día";
            notifBody = taskTitle + " (Plazo: " + dateStr + ")";
        } else {
            notifTitle = "🔔 ¡Vence hoy!";
            notifBody = taskTitle + " (Plazo: " + dateStr + ")";
        }

        postAudibleNotification(context, nm, (taskId.hashCode() * 31) ^ alertType, notifTitle, notifBody);
    }

    public static void showTestNotification(Context context) {
        ensureChannel(context);
        if (!hasNotificationPermission(context)) {
            return;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        postAudibleNotification(
                context,
                nm,
                99001,
                "🔔 Aviso de prueba con sonido",
                "Así sonarán los avisos cuando falte 1 día o venza una tarea."
        );
    }

    private static void postAudibleNotification(
            Context context,
            NotificationManager nm,
            int notificationId,
            String title,
            String body
    ) {
        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                context,
                notificationId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);

        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setSound(soundUri)
                .setVibrate(VIBRATION_PATTERN)
                .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build();

        nm.notify(notificationId, notification);
    }

    private static long daysUntil(long dueDateMillis) {
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);

        Calendar target = Calendar.getInstance();
        target.setTimeInMillis(dueDateMillis);
        target.set(Calendar.HOUR_OF_DAY, 0);
        target.set(Calendar.MINUTE, 0);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        return (target.getTimeInMillis() - today.getTimeInMillis()) / (24L * 60L * 60L * 1000L);
    }
}
