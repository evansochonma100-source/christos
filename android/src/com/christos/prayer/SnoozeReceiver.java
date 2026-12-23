package com.christos.prayer;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.Calendar;

public class SnoozeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String type = intent.getStringExtra(AlarmScheduler.EXTRA_TYPE);
        if (type == null || type.isEmpty()) type = "prayer";
        int hour = intent.getIntExtra(AlarmScheduler.EXTRA_HOUR, Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        int notifId = intent.getIntExtra("notif_id", AlarmScheduler.NOTIF_PRAYER);

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(notifId);
        }
        AlarmScheduler.scheduleSnooze(context, type, hour);
    }
}
