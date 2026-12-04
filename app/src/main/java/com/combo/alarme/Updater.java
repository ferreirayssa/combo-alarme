package com.combo.alarme;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Atualização pelo GitHub: lê as Releases (vX.Y.N, onde N é o versionCode)
 * e abre o ComboAlarme.apk mais novo no navegador para baixar e instalar.
 * As respostas vão para a tela em window.onUpdate({type, ...}).
 */
final class Updater {
    static final String RELEASES = "https://api.github.com/repos/ferreirayssa/combo-alarme/releases?per_page=20";

    static WeakReference<MainActivity> act = new WeakReference<>(null);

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

    static void error(String msg) {
        try { emit(new JSONObject().put("type", "error").put("msg", msg)); } catch (Exception ignored) { }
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
            try {
                HttpURLConnection c = open(RELEASES);
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] b = new byte[16384];
                    for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
                }
                JSONArray rel = new JSONArray(buf.toString("UTF-8"));
                long cur = currentCode(a), best = 0;
                String apk = null, bestName = null;
                JSONArray newer = new JSONArray();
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
                    newer.put(new JSONObject()
                            .put("n", n)
                            .put("name", r.optString("name", r.optString("tag_name")))
                            .put("notes", r.optString("body", ""))
                            .put("date", r.optString("published_at", "")));
                    if (n > best) { best = n; apk = url; bestName = r.optString("tag_name").replaceFirst("^v", ""); }
                }
                emit(new JSONObject().put("type", "info")
                        .put("current", currentName(a)).put("currentCode", cur)
                        .put("latest", bestName == null ? JSONObject.NULL : bestName)
                        .put("apk", apk == null ? JSONObject.NULL : apk)
                        .put("newer", newer));
            } catch (Exception e) {
                error("offline");
            }
        }).start();
    }

    /** Abre o download do APK novo no navegador; a pessoa instala pela notificação do download. */
    static void install(MainActivity a, String url) {
        act = new WeakReference<>(a);
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            emit(new JSONObject().put("type", "opened"));
        } catch (Exception e) {
            error("navegador");
        }
    }
}
