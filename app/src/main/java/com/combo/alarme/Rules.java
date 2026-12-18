package com.combo.alarme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Calcula o próximo toque de um alarme a partir da regra dele. Mesmas regras de matches() no index.html:
 * dates (dias marcados) sempre tocam; weekdays e scale tocam, menos nos dias em skip.
 * scale = {on: dias de trabalho, off: dias de folga, start: "AAAA-MM-DD"} e não tem fim.
 */
final class Rules {
    static final int MAX_DAYS = 800;

    private Rules() { }

    static boolean contains(JSONArray a, String v) {
        if (a != null) for (int i = 0; i < a.length(); i++) if (v.equals(a.optString(i))) return true;
        return false;
    }

    static boolean matches(JSONObject a, LocalDate d) {
        String k = d.toString();
        if (contains(a.optJSONArray("dates"), k)) return true;
        if (contains(a.optJSONArray("skip"), k)) return false;
        // JavaScript: domingo = 0; java.time: domingo = 7
        if (contains(a.optJSONArray("weekdays"), String.valueOf(d.getDayOfWeek().getValue() % 7))) return true;
        JSONObject s = a.optJSONObject("scale");
        if (s == null) return false;
        int on = s.optInt("on"), off = s.optInt("off");
        if (on < 1 || off < 0) return false;
        long diff = ChronoUnit.DAYS.between(LocalDate.parse(s.optString("start")), d);
        return diff >= 0 && diff % (on + off) < on;
    }

    /** Próximo toque depois de "min" que ainda não tocou ("fired" guarda id@horário); 0 se não houver. */
    static long next(JSONObject a, long min, JSONArray fired, ZoneId zone) {
        if (!a.optBoolean("enabled")) return 0;
        min = Math.max(min, a.optLong("since")); // não toca o que já tinha passado quando o alarme foi salvo
        String id = a.optString("id");
        JSONArray wd = a.optJSONArray("weekdays"), dt = a.optJSONArray("dates");
        if ((wd == null || wd.length() == 0) && (dt == null || dt.length() == 0) && a.optJSONObject("scale") == null) {
            long at = a.optLong("onceAt");
            return at > min && !contains(fired, id + "@" + at) ? at : 0;
        }
        LocalDate d = java.time.Instant.ofEpochMilli(min).atZone(zone).toLocalDate();
        for (int i = 0; i < MAX_DAYS; i++, d = d.plusDays(1)) {
            if (!matches(a, d)) continue;
            long at = d.atTime(a.optInt("h"), a.optInt("m")).atZone(zone).toInstant().toEpochMilli();
            if (at > min && !contains(fired, id + "@" + at)) return at;
        }
        return 0;
    }
}
