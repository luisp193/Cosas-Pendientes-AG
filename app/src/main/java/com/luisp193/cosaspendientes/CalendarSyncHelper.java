package com.luisp193.cosaspendientes;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import androidx.core.content.ContextCompat;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Syncs pending tasks directly into Android's native Calendar (Samsung Calendar / Google Calendar)
 * with audible reminders 1 day before (when due tomorrow) and on the due day itself.
 */
public final class CalendarSyncHelper {

    private CalendarSyncHelper() {}

    public static boolean hasCalendarPermission(Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
                == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Inserts or updates the Calendar event and its reminders for the given task.
     * Returns the calendar event ID (> 0) on success, or -1 if permission/calendar unavailable.
     */
    public static long upsertTaskEvent(Context context, TaskItem task) {
        if (!hasCalendarPermission(context)) {
            return task.calendarEventId;
        }
        if (!task.reminderEnabled) {
            if (task.calendarEventId > 0L) {
                deleteTaskEvent(context, task.calendarEventId);
            }
            return -1L;
        }

        ContentResolver cr = context.getContentResolver();
        long startMillis = computeEventStartMillis(task);
        long endMillis = startMillis + 30L * 60L * 1000L; // 30-minute timed event triggers sound alerts reliably

        SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy", new Locale("es", "ES"));
        String title = (task.completed ? "✓ " : "📌 ") + task.title;
        String description = "Tarea de Cosas Pendientes.\nPlazo: " + df.format(new Date(task.dueDateMillis));

        ContentValues values = new ContentValues();
        values.put(CalendarContract.Events.TITLE, title);
        values.put(CalendarContract.Events.DESCRIPTION, description);
        values.put(CalendarContract.Events.DTSTART, startMillis);
        values.put(CalendarContract.Events.DTEND, endMillis);
        values.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
        values.put(CalendarContract.Events.HAS_ALARM, task.completed ? 0 : 1);
        values.put(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE);

        long eventId = task.calendarEventId;
        boolean updated = false;

        if (eventId > 0L) {
            try {
                Uri updateUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId);
                // Solo eventos creados por la app (p. ej. tras importar una copia en otro móvil,
                // el id podría ser de un evento ajeno).
                int rows = cr.update(updateUri, values,
                        CalendarContract.Events.DESCRIPTION + " LIKE ?",
                        new String[]{"Tarea de Cosas Pendientes.%"});
                updated = (rows > 0);
            } catch (Exception ignored) {
                updated = false;
            }
        }

        if (!updated) {
            long calendarId = findBestWritableCalendarId(context);
            if (calendarId <= 0L) {
                return -1L;
            }
            values.put(CalendarContract.Events.CALENDAR_ID, calendarId);
            try {
                Uri inserted = cr.insert(CalendarContract.Events.CONTENT_URI, values);
                if (inserted == null) {
                    return -1L;
                }
                eventId = ContentUris.parseId(inserted);
            } catch (Exception e) {
                return -1L;
            }
        }

        if (eventId > 0L) {
            replaceEventReminders(cr, eventId, startMillis, task.completed);
        }
        return eventId;
    }

    public static void deleteTaskEvent(Context context, long eventId) {
        if (eventId <= 0L || !hasCalendarPermission(context)) {
            return;
        }
        try {
            Uri deleteUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId);
            context.getContentResolver().delete(deleteUri, null, null);
        } catch (Exception ignored) {
        }
    }

    private static void replaceEventReminders(ContentResolver cr, long eventId, long startMillis, boolean completed) {
        try {
            cr.delete(
                    CalendarContract.Reminders.CONTENT_URI,
                    CalendarContract.Reminders.EVENT_ID + " = ?",
                    new String[]{String.valueOf(eventId)}
            );
        } catch (Exception ignored) {
        }

        if (completed) {
            return;
        }

        // 1. Reminder 1 day before (1440 min = 24h before: "cuando falte un día / para mañana")
        insertReminder(cr, eventId, 1440);

        // 2. Reminder at the scheduled hour on the due day itself
        insertReminder(cr, eventId, 0);

        // 3. If task is due tomorrow (or later today) and the 24h-before alert already passed,
        // add an upcoming alert 2 minutes from now so the Calendar app ALSO notifies with sound today.
        long now = System.currentTimeMillis();
        long dayBeforeMillis = startMillis - 24L * 60L * 60L * 1000L;
        if (dayBeforeMillis <= now && startMillis > now + 3L * 60L * 1000L) {
            long targetSoon = now + 2L * 60L * 1000L;
            int minsBefore = (int) Math.max(1L, (startMillis - targetSoon) / 60000L);
            if (minsBefore != 1440 && minsBefore != 0) {
                insertReminder(cr, eventId, minsBefore);
            }
        }
    }

    private static void insertReminder(ContentResolver cr, long eventId, int minutesBefore) {
        ContentValues rv = new ContentValues();
        rv.put(CalendarContract.Reminders.EVENT_ID, eventId);
        rv.put(CalendarContract.Reminders.MINUTES, minutesBefore);
        rv.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
        try {
            cr.insert(CalendarContract.Reminders.CONTENT_URI, rv);
        } catch (Exception ignored) {
        }
    }

    public static long computeEventStartMillis(TaskItem task) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(task.dueDateMillis);
        cal.set(Calendar.HOUR_OF_DAY, task.reminderHour);
        cal.set(Calendar.MINUTE, task.reminderMinute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static long findBestWritableCalendarId(Context context) {
        String[] projection = new String[]{
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.ACCOUNT_TYPE,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.OWNER_ACCOUNT,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.VISIBLE
        };
        String selection = CalendarContract.Calendars.VISIBLE + " = 1 AND "
                + CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + " >= "
                + CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR;

        long bestId = -1L;
        int bestScore = -1;

        try (Cursor cursor = context.getContentResolver().query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                null,
                null
        )) {
            if (cursor == null) {
                return -1L;
            }
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                int isPrimary = cursor.getInt(1);
                String accountType = cursor.getString(2);
                String accountName = cursor.getString(3);
                String ownerAccount = cursor.getString(4);
                int access = cursor.getInt(5);

                int score = 10;
                if (isPrimary == 1) {
                    score += 100;
                }
                if (access >= CalendarContract.Calendars.CAL_ACCESS_OWNER) {
                    score += 40;
                }
                if ("com.google".equals(accountType)) {
                    score += 25;
                }
                if (accountName != null && accountName.equalsIgnoreCase(ownerAccount)) {
                    score += 15;
                }

                if (score > bestScore) {
                    bestScore = score;
                    bestId = id;
                }
            }
        } catch (Exception ignored) {
        }
        return bestId;
    }
}
