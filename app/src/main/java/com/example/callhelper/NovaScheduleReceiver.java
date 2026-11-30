package com.example.callhelper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** يُستدعى عند ساعة البداية أو النهاية: يعيد الجدولة لليوم التالي ثم يبلّغ الخدمة. */
public class NovaScheduleReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null || intent.getAction() == null) return;
            if (!NovaSchedule.MODE_SCHEDULED.equals(NovaSchedule.mode(ctx))) return;
            String action = intent.getAction();
            if (!NovaSchedule.ACTION_START.equals(action) && !NovaSchedule.ACTION_END.equals(action)) return;
            NovaSchedule.schedule(ctx); // الموعد التالي
            if (VoiceCommandService.requestScheduleEvent(action)) return;
            boolean want = ctx.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                    .getBoolean(MainActivity.PREF_WANT_RUNNING, false);
            if (!want) return;
            ctx.startForegroundService(new Intent(ctx, VoiceCommandService.class).setAction(action));
        } catch (Exception e) { Log.e("NovaSchedRcv", "onReceive", e); }
    }
}
