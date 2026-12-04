package com.combo.alarme;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Atualização pelo GitHub: lê as Releases (vX.Y.N, onde N é o versionCode),
 * baixa o ComboAlarme.apk mais novo e pede ao Android para instalar por cima.
 * As respostas vão para a tela em window.onUpdate({type, ...}).
 */
final class Updater {
    static final String RELEASES = "https://api.github.com/repos/ferreirayssa/combo-alarme/releases?per_page=20";
    static final String VERSION_JSON = "https://github.com/ferreirayssa/combo-alarme/releases/latest/download/version.json";

    static WeakReference<MainActivity> act = new WeakReference<>(null);
    static volatile boolean busy;

    private Updater() { }

    static long currentCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    /** "v1.0.13" -> 13 */
    static long tagNumber(String tag) {
        try { return Long.parseLong(tag.substring(tag.lastIndexOf('.') + 1).replaceAll("\\D", "")); }
        catch (Exception e) { return -1; }
    }

    static void emit(JSONObject o) {
        MainActivity a = act.get();
        if (a != null) a.runOnUiThread(() -> a.js("window.onUpdate&&onUpdate(" + JSONObject.quote(o.toString()) + ")"));
    }

    static void error(String msg) { error(msg, null); }

    /** detail: o motivo que o instalador do Android informou (EXTRA_STATUS_MESSAGE). */
    static void error(String msg, String detail) {
        try { emit(new JSONObject().put("type", "error").put("msg", msg).put("detail", detail == null ? "" : detail)); }
        catch (Exception ignored) { }
    }

    /** Plano B: baixar o APK pelo navegador e instalar pela notificação (só links do GitHub). */
    static boolean openInBrowser(Context c, String url) {
        if (url == null || !url.startsWith("https://github.com/")) return false;
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) { return false; }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "ComboAlarme");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        return c;
    }

    /** Procura versões mais novas que a instalada. */
    static void check(MainActivity a) {
        act = new WeakReference<>(a);
        new Thread(() -> {
            long cur = currentCode(a);
            try {
                JSONArray newer = new JSONArray();
                String apk = null, latest = null;
                long best = 0;
                // 1) version.json da última Release: link comum do GitHub, sem o limite de 60 consultas/hora da API
                String vj = null;
                try { vj = get(VERSION_JSON); } catch (HttpError e) { if (e.code != 404) throw e; }
                if (vj != null) {
                    JSONObject v = new JSONObject(vj);
                    JSONArray rel = v.optJSONArray("releases");
                    if (rel != null) for (int i = 0; i < rel.length(); i++) {
                        JSONObject r = rel.getJSONObject(i);
                        long n = r.optLong("n");
                        if (n > cur) newer.put(r);
                    }
                    JSONObject l = v.optJSONObject("latest");
                    if (l != null && l.optLong("n") > cur) { best = l.optLong("n"); apk = l.optString("apk"); latest = "1.0." + best; }
                } else {
                    // 2) Releases antigas sem version.json: usa a API
                    JSONArray rel = new JSONArray(get(RELEASES));
                    for (int i = 0; i < rel.length(); i++) {
                        JSONObject r = rel.getJSONObject(i);
                        if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
                        long n = tagNumber(r.optString("tag_name"));
                        if (n <= cur) continue;
                        String url = null;
                        JSONArray as = r.optJSONArray("assets");
                        if (as != null) for (int j = 0; j < as.length(); j++) {
                            String u = as.getJSONObject(j).optString("browser_download_url");
                            if (u.endsWith(".apk")) url = u;
                        }
                        if (url == null) continue;
                        newer.put(new JSONObject().put("n", n)
                                .put("name", r.optString("name", r.optString("tag_name")))
                                .put("notes", r.optString("body", ""))
                                .put("date", r.optString("published_at", "")));
                        if (n > best) { best = n; apk = url; latest = r.optString("tag_name").replaceFirst("^v", ""); }
                    }
                }
                emit(new JSONObject().put("type", "info")
                        .put("current", currentName(a)).put("currentCode", cur)
                        .put("latest", latest == null ? JSONObject.NULL : latest)
                        .put("apk", apk == null ? JSONObject.NULL : apk)
                        .put("newer", newer));
            } catch (HttpError e) {
                error(e.code == 403 || e.code == 429 ? "limite" : "falha", "HTTP " + e.code);
            } catch (java.net.UnknownHostException | java.net.ConnectException | java.net.SocketTimeoutException e) {
                error("offline", e.getClass().getSimpleName());
            } catch (Exception e) {
                error("falha", e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()));
            }
        }).start();
    }

    static final class HttpError extends Exception {
        final int code;
        HttpError(int code) { super("HTTP " + code); this.code = code; }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = open(url);
        int code = c.getResponseCode();
        if (code != 200) throw new HttpError(code);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
        }
        return buf.toString("UTF-8");
    }

    /** Baixa o APK direto para o instalador do Android (sem precisar de FileProvider). */
    static void install(MainActivity a, String url) {
        act = new WeakReference<>(a);
        if (busy) return;
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            try { emit(new JSONObject().put("type", "perm")); } catch (Exception ignored) { }
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception ignored) { }
            return;
        }
        busy = true;
        new Thread(() -> {
            PackageInstaller.Session s = null;
            try {
                HttpURLConnection c = open(url);
                c.setRequestProperty("Accept", "application/octet-stream");
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                long total = c.getContentLengthLong();
                PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(a.getPackageName());
                if (total > 0) p.setSize(total);
                s = pi.openSession(pi.createSession(p));
                try (InputStream in = c.getInputStream(); OutputStream out = s.openWrite("ComboAlarme.apk", 0, total > 0 ? total : -1)) {
                    byte[] b = new byte[65536];
                    long done = 0;
                    int last = -1;
                    for (int n; (n = in.read(b)) > 0; ) {
                        out.write(b, 0, n);
                        done += n;
                        int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        if (pct != last && (pct < 0 || pct % 2 == 0)) {
                            last = pct;
                            emit(new JSONObject().put("type", "progress").put("pct", pct));
                        }
                    }
                    s.fsync(out);
                }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent done = PendingIntent.getBroadcast(a, 3, new Intent(a, UpdateReceiver.class), flags);
                emit(new JSONObject().put("type", "installing"));
                s.commit(done.getIntentSender());
                s.close();
            } catch (Exception e) {
                if (s != null) try { s.abandon(); } catch (Exception ignored) { }
                busy = false;
                error("download");
            }
        }).start();
    }
}
