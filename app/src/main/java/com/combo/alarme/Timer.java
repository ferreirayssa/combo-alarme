package com.combo.alarme;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * Temporizador: a tela manda {total, run, end, remain} (ms). Rodando, ele vira um "adiado" com o id
 * __timer no AlarmStore, então toca pelo mesmo caminho do alarme, com o app fechado ou a tela bloqueada.
 * Enquanto conta, fica uma notificação com o tempo descendo e o botão Cancelar.
 */
public class Timer {
    static final String ID = "__timer";
    static final String CHANNEL = "temporizador_v1";
    static final int NID = 3;

    static String get(Context c) {
        return AlarmStore.prefs(c).getString("timer", "");
    }

    static void set(Context c, String json) {
        JSONObject t = null;
        try { if (json != null && !json.isEmpty()) t = new JSONObject(json); } catch (Exception ignored) { }
        if (t == null || t.optLong("total") <= 0) { clear(c, true); return; }
        AlarmStore.prefs(c).edit().putString("timer", t.toString()).commit();
        if (t.optBoolean("run")) AlarmStore.addSnooze(c, ID, t.optLong("end"), 0);
        else AlarmStore.clearSnooze(c, ID);
        notify(c, t);
    }

    /** unschedule=false quando o temporizador acabou de tocar (o agendamento já foi consumido). */
    static void clear(Context c, boolean unschedule) {
        AlarmStore.prefs(c).edit().remove("timer").commit();
        if (unschedule) AlarmStore.clearSnooze(c, ID);
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID);
    }

    private static String fmt(long ms) {
        long s = (ms + 999) / 1000, h = s / 3600, m = s / 60 % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s % 60)
                : String.format(Locale.US, "%02d:%02d", m, s % 60);
    }

    private static void notify(Context c, JSONObject t) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Temporizador em andamento", NotificationManager.IMPORTANCE_LOW);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);

        Intent open = new Intent(c, MainActivity.class).putExtra("tab", "tmr")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPI = PendingIntent.getActivity(c, 30, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cancelPI = PendingIntent.getBroadcast(c, 31, new Intent(c, Cancel.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setLargeIcon(MainActivity.logoBitmap(c))
                .setContentTitle("Temporizador")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STOPWATCH)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openPI)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(c, R.drawable.ic_stat), "Cancelar", cancelPI).build());
        if (t.optBoolean("run")) {
            long end = t.optLong("end");
            Calendar e = Calendar.getInstance();
            e.setTimeInMillis(end);
            b.setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setWhen(end)
                    .setShowWhen(true)
                    .setContentText(String.format(Locale.US, "Termina às %02d:%02d",
                            e.get(Calendar.HOUR_OF_DAY), e.get(Calendar.MINUTE)));
        } else {
            b.setShowWhen(false).setContentText("Pausado · faltam " + fmt(t.optLong("remain")));
        }
        try { nm.notify(NID, b.build()); } catch (Exception ignored) { /* sem permissão de notificação */ }
    }

    /** Botão Cancelar da notificação. */
    public static class Cancel extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            clear(c, true);
        }
    }
}
