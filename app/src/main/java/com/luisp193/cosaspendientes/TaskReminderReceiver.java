package com.luisp193.cosaspendientes;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.List;

/**
 * Receives scheduled task alarms and system boot/time-change events to keep reminders armed.
 */
public class TaskReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            ReminderScheduler.rescheduleAll(context);
            return;
        }

        String taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID);
        if (taskId == null || taskId.isEmpty()) {
            return;
        }

        // Verify the task still exists and hasn't been completed or disabled
        TaskStorage storage = new TaskStorage(context);
        List<TaskItem> tasks = storage.loadTasks();
        TaskItem match = null;
        for (TaskItem t : tasks) {
            if (taskId.equals(t.id)) {
                match = t;
                break;
            }
        }
        if (match == null || match.completed || !match.reminderEnabled) {
            return;
        }

        int alertType = intent.getIntExtra(
                ReminderScheduler.EXTRA_ALERT_TYPE,
                ReminderScheduler.ALERT_DAY_BEFORE
        );
        ReminderScheduler.showNotification(context, match.id, match.title, match.dueDateMillis, alertType);
    }
}
