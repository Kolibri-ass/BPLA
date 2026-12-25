package com.example.rpiiface;
import org.json.JSONException;
import org.json.JSONObject;
public class Device {
    public final String id;
    public boolean online;
    public String fw;
    public Double temp, hum, weight;
    public Integer pot, rssi;
    public boolean btn, led, relay;
    public Device(String id) {
        this.id = id;
    }
    public static Device fromJson(JSONObject o) throws JSONException {
        Device d = new Device(o.getString("id"));
        d.online = Json.bool(o, "online");
        d.fw = Json.str(o, "fw");
        JSONObject state = o.optJSONObject("state");
        if (state != null) {
            d.applyTelemetry(state);
        }
        return d;
    }
    public void applyTelemetry(JSONObject s) {
        String f = Json.str(s, "fw");
        if (f != null) fw = f;
        temp = Json.dbl(s, "temp");
        hum = Json.dbl(s, "hum");
        weight = Json.dbl(s, "weight"); // Добавили вес
        Double p = Json.dbl(s, "pot");
        pot = p == null ? null : p.intValue();
        Double r = Json.dbl(s, "rssi");
        rssi = r == null ? null : r.intValue();
        btn = Json.bool(s, "btn");
        led = Json.bool(s, "led");
        relay = Json.bool(s, "relay");
    }
    public void applyAck(JSONObject a) {
        if (a.has("led")) led = Json.bool(a, "led");
        if (a.has("relay")) relay = Json.bool(a, "relay");
    }
}