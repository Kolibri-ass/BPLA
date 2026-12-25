package com.example.rpiiface;
import org.json.JSONObject;
public final class Json {
    private Json() {}
    public static String str(JSONObject o, String k) {
        return (o.has(k) && !o.isNull(k)) ? o.optString(k) : null;
    }
    public static Double dbl(JSONObject o, String k) {
        if (!o.has(k) || o.isNull(k)) return null;
        double v = o.optDouble(k);
        return Double.isNaN(v) ? null : v;
    }
    public static boolean bool(JSONObject o, String k) {
        Object v = o.opt(k);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        return false;
    }
}