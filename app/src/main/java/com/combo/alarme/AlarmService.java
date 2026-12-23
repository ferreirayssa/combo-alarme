package com.combo.alarme;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

import org.json.JSONObject;

import java.io.File;
import java.util.Calendar;

/** Toca o som, vibra e mostra a tela cheia do alarme. */
public class AlarmService extends Service {
    static final String START = "start", DISMISS = "dismiss", SNOOZE = "snooze";
    static final String CHANNEL = "alarme_v1";
    static final long MAX_RING = 10 * 60_000L;

    static AlarmService inst;
    static AlarmActivity act;

    JSONObject alarm;
    String id;
    int left, mins;
    long started;
    private int nid = 1;
    /** Notificação com tela cheia? Só com o celular bloqueado/apagado (ou no teste): com ela, a Samsung abre a tela mesmo com a pessoa usando o celular. */
    private boolean fsi;
    private boolean screenRx;

    /** Usuário parou de mexer (tela apagou): troca a notificação pela tela cheia do alarme. */
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (inst != AlarmService.this || alarm == null) return;
            if (act != null) { openScreen(); return; } // já aberta: só traz para a frente
            // Uma notificação NOVA com tela cheia faz o Android abrir a tela com a tela apagada
            int old = nid;
            nid = nid == 1 ? 2 : 1;
            fsi = true;
            startForegroundNotif();
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(old);
            openScreen();
        }
    };

    private MediaPlayer mp;
    private Vibrator vib;
    private PowerManager.WakeLock wl;
    private final Handler h = new Handler(Looper.getMainLooper());
    private float vol = 0.3f;

    private final Runnable ramp = new Runnable() {
        @Override public void run() {
            if (mp == null) return;
            vol = Math.min(1f, vol + 0.05f);
            try { mp.setVolume(vol, vol); } catch (Exception ignored) { }
            if (vol < 1f) h.postDelayed(this, 1500);
        }
    };

    private final Runnable timeout = () -> {
        // Ninguém mexeu em 10 minutos: adia (se puder) ou desliga, como o relógio do Android
        if (canSnooze()) snooze(mins); else dismiss();
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        if (START.equals(a)) {
            stopRinging();
            inst = this;
            id = i.getStringExtra("id");
            if (id == null) id = AlarmStore.TEST_ID;
            left = i.getIntExtra("left", 0);
            alarm = AlarmStore.alarm(this, id);
            JSONObject sz = alarm.optJSONObject("snooze");
            mins = sz == null ? 5 : sz.optInt("interval", 5);
            started = System.currentTimeMillis();
            if (Timer.ID.equals(id)) Timer.clear(this, false); // acabou o tempo: some a contagem
            // Mexendo no celular: só a notificação (Desligar / Adiar); tocar nela abre a tela.
            // Tela apagada ou bloqueada: tela cheia. O teste sempre abre a tela, para dar para ver como fica.
            boolean open = AlarmStore.TEST_ID.equals(id) || !inUse();
            fsi = open;
            startForegroundNotif();
            startRinging();
            h.postDelayed(timeout, MAX_RING);
            if (!screenRx) {
                registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
                screenRx = true;
            }
            if (open) openScreen();
            if (act != null) act.refresh();
        } else if (DISMISS.equals(a)) {
            dismiss();
        } else if (SNOOZE.equals(a)) {
            snooze(i.getIntExtra("mins", mins));
        } else if (inst == null) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    /** Tela ligada e desbloqueada = a pessoa está usando o celular. */
    private boolean inUse() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        return pm.isInteractive() && !km.isKeyguardLocked();
    }

    private void openScreen() {
        try {
            startActivity(new Intent(this, AlarmActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { /* a tela cheia da notificação cuida disso */ }
    }

    boolean canSnooze() {
        if (alarm == null) return false;
        JSONObject sz = alarm.optJSONObject("snooze");
        return sz != null && sz.optBoolean("on", true) && left != 0;
    }

    void dismiss() {
        if (id != null) AlarmStore.clearSnooze(this, id);
        finishAll();
    }

    void snooze(int m) {
        if (!canSnooze()) { dismiss(); return; }
        mins = m;
        AlarmStore.addSnooze(this, id, System.currentTimeMillis() + m * 60_000L, left < 0 ? -1 : left - 1);
        finishAll();
    }

    private void finishAll() {
        stopRinging();
        h.removeCallbacksAndMessages(null);
        AlarmActivity a = act;
        if (a != null) a.finish();
        unregisterScreen();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.cancel(1);
        nm.cancel(2);
        nid = 1;
        inst = null;
        stopSelf();
    }

    /** Título da tela e da notificação: o temporizador avisa que o tempo acabou. */
    String title() {
        return Timer.ID.equals(id) ? "Acabou o tempo!" : greeting();
    }

    static String greeting() {
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hr < 12 ? "Combo Bom diaa!!" : hr < 18 ? "Combo Boa tardee!!" : "Combo Boa noitee!!";
    }

    private PendingIntent servicePI(String action, int req) {
        Intent i = new Intent(this, AlarmService.class).setAction(action).putExtra("mins", mins);
        return PendingIntent.getService(this, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void startForegroundNotif() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Alarmes", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setBypassDnd(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);

        Intent ai = new Intent(this, AlarmActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        PendingIntent full = PendingIntent.getActivity(this, 10, ai,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String label = alarm.optString("label", "");
        Calendar now = Calendar.getInstance();
        String time = String.format("%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE));
        String nm1 = AlarmStore.name(this);

        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title())
                .setContentText((label.isEmpty() ? "Alarme" : label) + " · " + time + (nm1.isEmpty() ? "" : " · " + nm1))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setContentIntent(full)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stat), "Desligar", servicePI(DISMISS, 11)).build());
        if (fsi) b.setFullScreenIntent(full, true);
        if (canSnooze()) {
            b.addAction(new Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat), "Adiar " + mins + " min", servicePI(SNOOZE, 12)).build());
        }
        Notification n = b.build();
        n.flags |= Notification.FLAG_INSISTENT;
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(nid, n);
        }
    }

    static int rawId(String tone) {
        switch (tone) {
            case "manha": return R.raw.manha;
            case "sininho": return R.raw.sininho;
            case "marimba": return R.raw.marimba;
            case "digital": return R.raw.digital;
            case "antigo": return R.raw.antigo;
            default: return R.raw.classico;
        }
    }

    /** Sons de meme: ficam em assets/www/sons para a tela também conseguir tocar a prévia. */
    static String asset(String tone) {
        switch (tone) {
            case "fnaf": return "fnaf.mp3";
            case "jojo": return "jojo_toddyn.mp3";
            case "sirene": return "sirene.mp3";
            default: return null;
        }
    }

    private void startRinging() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "combo:alarme");
        wl.acquire(MAX_RING + 60_000L);

        JSONObject snd = alarm.optJSONObject("sound");
        if (snd == null || snd.optBoolean("on", true)) {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            try {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                if (am.getStreamVolume(AudioManager.STREAM_ALARM) < max * 0.6) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, (int) Math.ceil(max * 0.7), 0);
                }
            } catch (Exception ignored) { }
            String tone = snd == null ? "classico" : snd.optString("tone", "classico");
            if (!startPlayer(tone)) startPlayer("classico");
        }

        JSONObject v = alarm.optJSONObject("vib");
        if (v == null || v.optBoolean("on", true)) {
            vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            long[] p = pattern(v == null ? "basica" : v.optString("pattern", "basica"));
            VibrationEffect e = VibrationEffect.createWaveform(p, 0);
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    vib.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
                } else {
                    vib.vibrate(e, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
                }
            } catch (Exception ignored) { }
        }
    }

    /** Escolhe o arquivo do som. Usado pelo alarme e pela prévia na tela (MainActivity.previewTone). */
    static void setSource(Context c, MediaPlayer mp, String tone) throws Exception {
        File f = new File(c.getFilesDir(), "custom_sound");
        if ("custom".equals(tone) && f.exists()) {
            mp.setDataSource(f.getPath());
        } else if (tone.startsWith("sys:")) {
            // Toque de alarme do próprio celular (o mesmo que o app Relógio oferece)
            mp.setDataSource(c, Uri.parse(tone.substring(4)));
        } else if (asset(tone) != null) {
            try (AssetFileDescriptor fd = c.getAssets().openFd("www/sons/" + asset(tone))) {
                mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            }
        } else {
            mp.setDataSource(c, Uri.parse("android.resource://" + c.getPackageName() + "/" + rawId(tone)));
        }
    }

    private boolean startPlayer(String tone) {
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            setSource(this, mp, tone);
            mp.setLooping(true);
            mp.prepare();
            vol = 0.3f;
            mp.setVolume(vol, vol);
            mp.start();
            h.postDelayed(ramp, 1500);
            return true;
        } catch (Exception e) {
            if (mp != null) { try { mp.release(); } catch (Exception ignored) { } mp = null; }
            return false;
        }
    }

    static long[] pattern(String k) {
        switch (k) {
            case "coracao": return new long[]{0, 150, 100, 150, 800};
            case "rapida": return new long[]{0, 100, 80, 100, 80, 100, 600};
            case "longa": return new long[]{0, 1500, 600};
            case "pulsar": return new long[]{0, 300, 200, 300, 200, 900, 800};
            default: return new long[]{0, 800, 400, 800, 1000};
        }
    }

    private void stopRinging() {
        h.removeCallbacks(ramp);
        h.removeCallbacks(timeout);
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) { }
            try { mp.release(); } catch (Exception ignored) { }
            mp = null;
        }
        if (vib != null) { try { vib.cancel(); } catch (Exception ignored) { } vib = null; }
        if (wl != null && wl.isHeld()) { try { wl.release(); } catch (Exception ignored) { } }
        wl = null;
    }

    private void unregisterScreen() {
        if (!screenRx) return;
        try { unregisterReceiver(screenOff); } catch (Exception ignored) { }
        screenRx = false;
    }

    @Override
    public void onDestroy() {
        unregisterScreen();
        stopRinging();
        if (inst == this) inst = null;
        super.onDestroy();
    }
}
