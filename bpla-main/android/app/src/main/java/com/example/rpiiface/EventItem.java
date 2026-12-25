package com.example.rpiiface;
import org.json.JSONObject;
public class EventItem {
    public final double ts;
    public final String dev, level, msg;
    public EventItem(double ts, String dev, String level, String msg) {
        this.ts = ts;
        this.dev = dev;
        this.level = level;
        this.msg = msg;
    }
    public static EventItem fromJson(JSONObject o) {
        return new EventItem(o.optDouble("ts"), o.optString("dev"), o.optString("level"), o.optString("msg"));
    }
}