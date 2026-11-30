package com.combo.alarme;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        JSONObject n = AlarmStore.take(c);
        if (n != null && n.optLong("at") > System.currentTimeMillis() - AlarmStore.STALE) {
            String id = n.optString("id");
            int left;
            if (n.optBoolean("snz")) {
                left = n.optInt("left", 0);
            } else {
                JSONObject sz = AlarmStore.alarm(c, id).optJSONObject("snooze");
                left = (sz != null && sz.optBoolean("on", true)) ? sz.optInt("times", 3) : 0;
            }
            Intent s = new Intent(c, AlarmService.class)
                    .setAction(AlarmService.START)
                    .putExtra("id", id)
                    .putExtra("left", left);
            c.startForegroundService(s);
        }
        AlarmStore.schedule(c);
    }
}
