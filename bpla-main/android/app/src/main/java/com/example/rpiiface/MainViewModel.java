package com.example.rpiiface;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
public class MainViewModel extends AndroidViewModel {
    public final MutableLiveData<List<Device>> devices = new MutableLiveData<>(new ArrayList<>());
    public final MutableLiveData<List<EventItem>> events = new MutableLiveData<>(new ArrayList<>());
    public final MutableLiveData<Boolean> connected = new MutableLiveData<>(false);
    public final MutableLiveData<String> error = new MutableLiveData<>(null);
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Map<String, Device> map = new TreeMap<>();
    private final List<EventItem> eventList = new ArrayList<>();
    private String baseUrl;
    private String apiKey;
    private ApiClient api;
    private WebSocket socket;
    private int generation = 0;
    public MainViewModel(@NonNull Application app) {
        super(app);
        prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE);
        baseUrl = prefs.getString("url", "http://10.0.2.2:8000");
        apiKey = prefs.getString("key", "change-me");
        connect();
    }
    public String getBaseUrl() { return baseUrl; }
    public String getApiKey() { return apiKey; }
    public void saveSettings(String url, String key) {
        baseUrl = url; apiKey = key;
        prefs.edit().putString("url", url).putString("key", key).apply();
        map.clear(); eventList.clear(); error.setValue(null); publish(); connect();
    }
    private void connect() {
        generation++;
        if (socket != null) socket.cancel();
        if (api != null) api.shutdown();
        api = new ApiClient(baseUrl, apiKey);
        refresh();
        openSocket(api, generation);
    }
    public void refresh() {
        final ApiClient client = api;
        final int gen = generation;
        if (client == null) return;
        io.execute(() -> {
            try {
                final List<Device> d = client.devices();
                final List<EventItem> e = client.events(100);
                main.post(() -> {
                    if (gen != generation) return;
                    map.clear();
                    for (Device x : d) map.put(x.id, x);
                    eventList.clear(); eventList.addAll(e);
                    error.setValue(null); publish();
                });
            } catch (Exception ex) {
                main.post(() -> { if (gen == generation) error.setValue(message(ex)); });
            }
        });
    }
    private void openSocket(final ApiClient client, final int gen) {
        try {
            socket = client.openSocket(new WebSocketListener() {
                @Override
                public void onOpen(@NonNull WebSocket ws, @NonNull Response response) {
                    main.post(() -> { if (gen == generation) { connected.setValue(true); refresh(); } });
                }
                @Override
                public void onMessage(@NonNull WebSocket ws, @NonNull String text) {
                    try {
                        final JSONObject m = new JSONObject(text);
                        main.post(() -> { if (gen == generation) handlePush(m); });
                    } catch (Exception ignored) {}
                }
                @Override
                public void onClosed(@NonNull WebSocket ws, int code, @NonNull String reason) { reconnect(client, gen); }
                @Override
                public void onFailure(@NonNull WebSocket ws, @NonNull Throwable t, Response response) { reconnect(client, gen); }
            });
        } catch (Exception e) { error.setValue(message(e)); }
    }
    private void reconnect(final ApiClient client, final int gen) {
        main.post(() -> {
            if (gen != generation) return;
            connected.setValue(false);
            main.postDelayed(() -> { if (gen == generation) openSocket(client, gen); }, 3000);
        });
    }
    private void handlePush(JSONObject m) {
        String type = m.optString("type");
        if (type.equals("telemetry")) {
            JSONObject data = m.optJSONObject("data");
            if (data == null) return;
            Device d = get(m.optString("dev"));
            d.applyTelemetry(data); d.online = true; publish();
        } else if (type.equals("status")) {
            Device d = get(m.optString("dev"));
            d.online = m.optBoolean("online"); publish();
        } else if (type.equals("event")) {
            eventList.add(0, EventItem.fromJson(m));
            while (eventList.size() > 200) eventList.remove(eventList.size() - 1);
            publish();
        }
    }
    private Device get(String id) {
        Device d = map.get(id);
        if (d == null) { d = new Device(id); map.put(id, d); }
        return d;
    }
    private void publish() {
        devices.setValue(new ArrayList<>(map.values()));
        events.setValue(new ArrayList<>(eventList));
    }
    public void setOutput(final String dev, final String target, final boolean on) {
        final ApiClient client = api;
        final int gen = generation;
        if (client == null) return;
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("cmd", "set").put("target", target).put("value", on ? 1 : 0);
                final JSONObject ack = client.command(dev, body);
                main.post(() -> {
                    if (gen != generation) return;
                    if (ack.optBoolean("ok")) get(dev).applyAck(ack);
                    else error.setValue("БПЛА отклонил команду: " + ack.optString("err"));
                    publish();
                });
            } catch (Exception ex) {
                main.post(() -> {
                    if (gen != generation) return;
                    error.setValue(message(ex)); publish();
                });
            }
        });
    }
    private static String message(Exception e) { return e.getMessage() != null ? e.getMessage() : "Ошибка сети"; }
    @Override
    protected void onCleared() {
        generation++;
        if (socket != null) socket.cancel();
        if (api != null) api.shutdown();
        io.shutdown();
    }
}