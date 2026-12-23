package com.combo.alarme;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Guarda os alarmes que a tela (WebView) envia e agenda o próximo
 * com AlarmManager.setAlarmClock — o mesmo mecanismo do app Relógio.
 */
public class AlarmStore {
    static final String TEST_ID = "__teste";
    static final long STALE = 15 * 60_000L; // toca alarmes perdidos de até 15 min atrás (ex.: celular reiniciando)

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("combo", Context.MODE_PRIVATE);
    }

    static JSONObject data(Context c) {
        try { return new JSONObject(prefs(c).getString("data", "{}")); }
        catch (JSONException e) { return new JSONObject(); }
    }

    static JSONArray arr(Context c, String key) {
        try { return new JSONArray(prefs(c).getString(key, "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    static String name(Context c) { return data(c).optString("name", ""); }

    static JSONObject alarm(Context c, String id) {
        JSONObject all = data(c).optJSONObject("alarms");
        JSONObject a = all == null ? null : all.optJSONObject(id);
        if (a != null) return a;
        a = new JSONObject();
        try {
            a.put("id", id);
            boolean timer = Timer.ID.equals(id);
            a.put("label", TEST_ID.equals(id) ? "Teste" : timer ? "Temporizador" : "");
            a.put("bg", "roxo");
            a.put("sound", new JSONObject().put("on", true).put("tone", "classico"));
            a.put("vib", new JSONObject().put("on", true).put("pattern", "basica"));
            a.put("snooze", new JSONObject().put("on", !timer).put("interval", 5).put("times", timer ? 0 : 3));
        } catch (JSONException ignored) { }
        return a;
    }

    /**
     * Recebe da tela: {v:2, name, accent, settings, customSound, alarms:{id: alarme com a regra}}.
     * É a cópia principal dos dados: a tela lê daqui ao abrir (MainActivity.loadData).
     * Antes da v2 vinha uma lista pronta de horários em "events"; next() ainda a aceita até o app ser aberto.
     */
    static synchronized void sync(Context c, String json) {
        prefs(c).edit().putString("data", json).commit();
        JSONObject all = data(c).optJSONObject("alarms");
        JSONArray s = arr(c, "snoozes"), out = new JSONArray();
        for (int i = 0; i < s.length(); i++) {
            JSONObject o = s.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id");
            if (TEST_ID.equals(id) || Timer.ID.equals(id) || (all != null && all.has(id))) out.put(o);
        }
        prefs(c).edit().putString("snoozes", out.toString()).commit();
        schedule(c);
    }

    static synchronized void addSnooze(Context c, String id, long at, int left) {
        JSONArray s = arr(c, "snoozes"), out = new JSONArray();
        for (int i = 0; i < s.length(); i++) {
            JSONObject o = s.optJSONObject(i);
            if (o != null && !id.equals(o.optString("id"))) out.put(o);
        }
        try { out.put(new JSONObject().put("id", id).put("at", at).put("left", left).put("snz", true)); }
        catch (JSONException ignored) { }
        prefs(c).edit().putString("snoozes", out.toString()).commit();
        schedule(c);
    }

    static synchronized void clearSnooze(Context c, String id) {
        JSONArray s = arr(c, "snoozes"), out = new JSONArray();
        for (int i = 0; i < s.length(); i++) {
            JSONObject o = s.optJSONObject(i);
            if (o != null && !id.equals(o.optString("id"))) out.put(o);
        }
        prefs(c).edit().putString("snoozes", out.toString()).commit();
        schedule(c);
    }

    /** Próximo alarme (normal ou adiado) que ainda não tocou. */
    static JSONObject next(Context c) {
        long now = System.currentTimeMillis(), min = now - STALE;
        JSONArray fired = arr(c, "fired");
        JSONObject best = null;
        JSONObject data = data(c);
        if (data.optInt("v") >= 2) {
            JSONObject all = data.optJSONObject("alarms");
            JSONArray ids = all == null ? null : all.names();
            for (int i = 0; ids != null && i < ids.length(); i++) {
                String id = ids.optString(i);
                try {
                    long at = Rules.next(all.getJSONObject(id), min, fired, java.time.ZoneId.systemDefault());
                    if (at > 0 && (best == null || at < best.optLong("at"))) best = new JSONObject().put("id", id).put("at", at);
                } catch (Exception ignored) { } // um alarme com dado inválido não pode derrubar os outros
            }
        }
        JSONArray ev = data.optJSONArray("events");
        if (ev != null) for (int i = 0; i < ev.length(); i++) {
            JSONObject o = ev.optJSONObject(i);
            if (o == null) continue;
            long at = o.optLong("at");
            if (at <= min || contains(fired, o.optString("id") + "@" + at)) continue;
            if (best == null || at < best.optLong("at")) best = o;
        }
        JSONArray s = arr(c, "snoozes");
        for (int i = 0; i < s.length(); i++) {
            JSONObject o = s.optJSONObject(i);
            if (o == null) continue;
            long at = o.optLong("at");
            if (at <= min) continue;
            if (best == null || at < best.optLong("at")) best = o;
        }
        return best;
    }

    static boolean contains(JSONArray a, String v) {
        for (int i = 0; i < a.length(); i++) if (v.equals(a.optString(i))) return true;
        return false;
    }

    static PendingIntent firePI(Context c) {
        return PendingIntent.getBroadcast(c, 1, new Intent(c, AlarmReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static synchronized void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent fire = firePI(c);
        JSONObject n = next(c);
        if (n == null) {
            am.cancel(fire);
            prefs(c).edit().remove("next").commit();
            return;
        }
        prefs(c).edit().putString("next", n.toString()).commit();
        long at = Math.max(n.optLong("at"), System.currentTimeMillis() + 1500);
        PendingIntent show = PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), fire);
        } catch (SecurityException e) {
            // Sem permissão de alarme exato (raro): usa o melhor disponível
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire);
        }
    }

    /** Chamado quando o AlarmManager dispara: marca o alarme como tocado e devolve ele. */
    static synchronized JSONObject take(Context c) {
        JSONObject n;
        try { n = new JSONObject(prefs(c).getString("next", "")); }
        catch (JSONException e) { return null; }
        String id = n.optString("id");
        long at = n.optLong("at");
        if (n.optBoolean("snz")) {
            JSONArray s = arr(c, "snoozes"), out = new JSONArray();
            for (int i = 0; i < s.length(); i++) {
                JSONObject o = s.optJSONObject(i);
                if (o == null) continue;
                if (id.equals(o.optString("id")) && o.optLong("at") == at) continue;
                out.put(o);
            }
            prefs(c).edit().putString("snoozes", out.toString()).commit();
        } else {
            JSONArray f = arr(c, "fired"), out = new JSONArray();
            long lim = System.currentTimeMillis() - 3 * 86_400_000L;
            for (int i = 0; i < f.length(); i++) {
                String k = f.optString(i);
                try { if (Long.parseLong(k.substring(k.lastIndexOf('@') + 1)) > lim) out.put(k); }
                catch (Exception ignored) { }
            }
            out.put(id + "@" + at);
            prefs(c).edit().putString("fired", out.toString()).commit();
        }
        prefs(c).edit().remove("next").commit();
        return n;
    }
}
