package com.christos.prayer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.Calendar;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String type = intent.getStringExtra(AlarmScheduler.EXTRA_TYPE);
        if (type == null || type.isEmpty()) type = "prayer";
        int hour = intent.getIntExtra(AlarmScheduler.EXTRA_HOUR, Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        boolean isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_SNOOZE, false);

        AlarmScheduler.postReminderNotification(context, type, hour, false);

        // Always chain the next hourly reminder so background reminders keep running forever
        if (!isSnooze) {
            AlarmScheduler.scheduleNextAlarms(context);
        }
    }
}
