package com.combo.alarme;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;

/** Tela principal: a mesma interface do PWA rodando dentro do app, com acesso ao alarme nativo. */
public class MainActivity extends Activity {
    private static final int REQ_FILE = 42, REQ_NOTIF = 7;
    private WebView wv;
    private ValueCallback<Uri[]> fileCb;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        wv = new WebView(this);
        setContentView(wv);
        wv.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER); // sem o efeito elástico, que arrasta os botões fixos junto
        wv.setVerticalScrollBarEnabled(false);
        wv.setHorizontalScrollBarEnabled(false);
        // Usa as cores do último tema escolhido, para não piscar preto no tema claro
        applyBars(AlarmStore.prefs(this).getString("barColor", "#0e0e11"),
                AlarmStore.prefs(this).getBoolean("barLight", false));
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        // Mantém o layout igual mesmo com "tamanho da fonte" grande nas configurações do Android
        s.setTextZoom(100);
        wv.addJavascriptInterface(new Bridge(), "Android");
        wv.setWebViewClient(new WebViewClient());
        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(p.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
        wv.loadUrl("file:///android_asset/www/index.html");

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
        AlarmStore.schedule(this);
        pendingTab = getIntent().getStringExtra("tab");
    }

    /** Aba pedida pela notificação (ex.: temporizador). A tela pega em takeTab() ao carregar. */
    private String pendingTab;

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String t = i.getStringExtra("tab");
        if (t != null && wv != null) wv.evaluateJavascript("window.openTab&&openTab(" + JSONObject.quote(t) + ")", null);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        notifyWeb();
    }

    @Override
    protected void onResume() {
        super.onResume();
        notifyWeb();
    }

    private void applyBars(String hex, boolean light) {
        int c;
        try { c = Color.parseColor(hex); } catch (Exception e) { c = Color.BLACK; }
        getWindow().setStatusBarColor(c);
        getWindow().setNavigationBarColor(c);
        if (wv != null) wv.setBackgroundColor(c);
        int f = getWindow().getDecorView().getSystemUiVisibility();
        int lf = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(light ? (f | lf) : (f & ~lf));
    }

    static final String[] LOGOS = {"original", "noite", "aurora", "rosa", "sol", "floresta", "preto", "claro"};

    private ComponentName logoComp(String k) {
        return logoComp(this, k);
    }

    static ComponentName logoComp(Context c, String k) {
        return new ComponentName(c.getPackageName(), "com.combo.alarme.Logo" + Character.toUpperCase(k.charAt(0)) + k.substring(1));
    }

    /** Logo escolhida em Aparência: "original" vem ligado de fábrica; os outros só contam se foram ligados. */
    static String currentLogo(Context c) {
        PackageManager pm = c.getPackageManager();
        for (String k : LOGOS) {
            if ("original".equals(k)) continue;
            if (pm.getComponentEnabledSetting(logoComp(c, k)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return k;
        }
        return "original";
    }

    /** A logo escolhida como imagem, para as notificações usarem o mesmo ícone do app. */
    static android.graphics.Bitmap logoBitmap(Context c) {
        try {
            String k = currentLogo(c);
            int id = "original".equals(k) ? R.mipmap.ic_launcher
                    : c.getResources().getIdentifier("ic_logo_" + k, "mipmap", c.getPackageName());
            android.graphics.drawable.Drawable d = c.getDrawable(id == 0 ? R.mipmap.ic_launcher : id);
            int px = (int) (64 * c.getResources().getDisplayMetrics().density);
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(b);
            d.setBounds(0, 0, px, px);
            d.draw(cv);
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    private MediaPlayer preview;

    private void stopPreview() {
        if (preview != null) {
            try { preview.stop(); } catch (Exception ignored) { }
            try { preview.release(); } catch (Exception ignored) { }
            preview = null;
        }
    }

    /** Prévia pelo canal de ALARME, igual ao alarme de verdade (não depende do volume de mídia). */
    private void playPreview(String tone) {
        stopPreview();
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            AlarmService.setSource(this, mp, tone);
            // Memes tocam inteiros, uma vez só; os toques curtos repetem até a tela mandar parar
            mp.setLooping(AlarmService.asset(tone) == null);
            mp.setOnCompletionListener(m -> { if (preview == m) stopPreview(); });
            mp.prepare();
            mp.start();
            preview = mp;
        } catch (Exception e) {
            try { mp.release(); } catch (Exception ignored) { }
        }
    }

    @Override
    protected void onPause() {
        stopPreview();
        super.onPause();
    }

    /** Executa um código na tela (usado pelo Updater para mandar o andamento). */
    void js(String code) {
        if (wv != null) wv.evaluateJavascript(code, null);
    }

    private void notifyWeb() {
        if (wv != null) wv.evaluateJavascript("window.onNativeResume&&onNativeResume()", null);
    }

    @Override
    public void onBackPressed() {
        wv.evaluateJavascript("(window.handleBack&&handleBack())?'1':'0'", v -> {
            if (v == null || !v.contains("1")) moveTaskToBack(true);
        });
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) { }
        }
    }

    /** Funções que a interface (JavaScript) pode chamar: window.Android.xxx() */
    class Bridge {
        /** Alarmes e preferências guardados no Android (o último JSON recebido em sync). */
        @JavascriptInterface
        public String loadData() {
            return AlarmStore.prefs(MainActivity.this).getString("data", "");
        }

        @JavascriptInterface
        public void sync(String json) {
            AlarmStore.sync(MainActivity.this, json);
        }

        @JavascriptInterface
        public void setBars(String hex, boolean light) {
            AlarmStore.prefs(MainActivity.this).edit().putString("barColor", hex).putBoolean("barLight", light).apply();
            runOnUiThread(() -> applyBars(hex, light));
        }

        /** Troca o ícone do app na tela do celular: liga só o atalho (activity-alias) da logo escolhida. */
        @JavascriptInterface
        public boolean setLogo(String key) {
            String want = null;
            for (String k : LOGOS) if (k.equals(key)) want = k;
            if (want == null) return false;
            PackageManager pm = getPackageManager();
            try {
                // Liga o novo antes de desligar os outros, para o app nunca ficar sem ícone
                pm.setComponentEnabledSetting(logoComp(want), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
                for (String k : LOGOS) if (!k.equals(want))
                    pm.setComponentEnabledSetting(logoComp(k), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public String getLogo() {
            return currentLogo(MainActivity.this);
        }

        /** Lista os toques de alarme que vêm no celular: [{t: título, u: endereço}] */
        @JavascriptInterface
        public String systemSounds() {
            JSONArray out = new JSONArray();
            for (int type : new int[]{RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE}) {
                if (out.length() > 0) break; // só usa os toques de chamada se não houver de alarme
                try {
                    RingtoneManager rm = new RingtoneManager((Context) MainActivity.this);
                    rm.setType(type);
                    Cursor c = rm.getCursor();
                    java.util.HashSet<String> seen = new java.util.HashSet<>();
                    while (c.moveToNext()) {
                        String t = c.getString(RingtoneManager.TITLE_COLUMN_INDEX);
                        Uri u = rm.getRingtoneUri(c.getPosition());
                        if (t == null || u == null || !seen.add(t)) continue;
                        out.put(new JSONObject().put("t", t).put("u", u.toString()));
                    }
                    c.close();
                } catch (Exception ignored) { }
            }
            return out.toString();
        }

        @JavascriptInterface
        public String appVersion() {
            return Updater.currentName(MainActivity.this);
        }

        @JavascriptInterface
        public void checkUpdate() {
            Updater.check(MainActivity.this);
        }

        @JavascriptInterface
        public void installUpdate(String url) {
            runOnUiThread(() -> Updater.install(MainActivity.this, url));
        }

        @JavascriptInterface
        public boolean openInBrowser(String url) {
            return Updater.openInBrowser(MainActivity.this, url);
        }

        @JavascriptInterface
        public void previewTone(String tone) {
            runOnUiThread(() -> playPreview(tone));
        }

        @JavascriptInterface
        public void previewSystem(String uri) {
            runOnUiThread(() -> playPreview("sys:" + uri));
        }

        @JavascriptInterface
        public void stopSoundPreview() {
            runOnUiThread(MainActivity.this::stopPreview);
        }

        @JavascriptInterface
        public void clearSnooze(String id) {
            AlarmStore.clearSnooze(MainActivity.this, id);
        }

        @JavascriptInterface
        public void test() {
            AlarmStore.addSnooze(MainActivity.this, AlarmStore.TEST_ID, System.currentTimeMillis() + 10_000L, 3);
        }

        @JavascriptInterface
        public String takeTab() {
            String t = pendingTab;
            pendingTab = null;
            return t == null ? "" : t;
        }

        @JavascriptInterface
        public String timerGet() {
            return Timer.get(MainActivity.this);
        }

        @JavascriptInterface
        public void timerSet(String json) {
            Timer.set(MainActivity.this, json);
        }

        @JavascriptInterface
        public String nextInfo() {
            return AlarmStore.prefs(MainActivity.this).getString("next", "");
        }

        @JavascriptInterface
        public boolean saveCustomSound(String dataUrl) {
            try {
                String b64 = dataUrl.substring(dataUrl.indexOf(',') + 1);
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "custom_sound"))) {
                    out.write(bytes);
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public String status() {
            JSONObject o = new JSONObject();
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                o.put("notif", nm.areNotificationsEnabled());
                o.put("full", Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent());
                o.put("exact", Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms());
                o.put("battery", pm.isIgnoringBatteryOptimizations(getPackageName()));
                o.put("overlay", Settings.canDrawOverlays(MainActivity.this));
                o.put("sdk", Build.VERSION.SDK_INT);
                o.put("maker", Build.MANUFACTURER);
            } catch (Exception ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void openSetting(String kind) {
            runOnUiThread(() -> {
                Uri pkg = Uri.parse("package:" + getPackageName());
                switch (kind) {
                    case "notif":
                        if (Build.VERSION.SDK_INT >= 33
                                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
                        } else {
                            open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                        }
                        break;
                    case "full":
                        open(new Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", pkg));
                        break;
                    case "exact":
                        open(new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM", pkg));
                        break;
                    case "overlay":
                        open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg));
                        break;
                    case "battery":
                        open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg));
                        break;
                    default:
                        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
                }
            });
        }
    }
}
