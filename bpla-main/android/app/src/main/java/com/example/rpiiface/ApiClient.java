package com.example.rpiiface;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
public class ApiClient {
    public static class ApiException extends IOException {
        public ApiException(String message) { super(message); }
    }

    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");
    private final String base;
    private final String apiKey;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build();

    public ApiClient(String baseUrl, String apiKey) {
        String b = baseUrl.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.base = b;
        this.apiKey = apiKey;
    }
    private Request.Builder request(String path) {
        return new Request.Builder().url(base + path).header("X-API-Key", apiKey);
    }
    private String execute(Request req) throws IOException {
        try (Response r = http.newCall(req).execute()) {
            String body = r.body() != null ? r.body().string() : "";
            if (!r.isSuccessful()) {
                String detail = "";
                try { detail = new JSONObject(body).optString("detail"); } catch (JSONException ignored) {}
                throw new ApiException(detail.isEmpty() ? "HTTP " + r.code() : detail);
            }
            return body;
        }
    }
    public List<Device> devices() throws IOException, JSONException {
        JSONArray arr = new JSONArray(execute(request("/api/devices").build()));
        List<Device> list = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) list.add(Device.fromJson(arr.getJSONObject(i)));
        return list;
    }
    public List<EventItem> events(int limit) throws IOException, JSONException {
        JSONArray arr = new JSONArray(execute(request("/api/events?limit=" + limit).build()));
        List<EventItem> list = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) list.add(EventItem.fromJson(arr.getJSONObject(i)));
        return list;
    }
    public JSONObject command(String id, JSONObject body) throws IOException, JSONException {
        Request req = request("/api/devices/" + id + "/command")
                .post(RequestBody.create(body.toString(), JSON_TYPE)).build();
        return new JSONObject(execute(req));
    }
    public WebSocket openSocket(WebSocketListener listener) throws IOException {
        String url = base.replaceFirst("http", "ws") + "/ws/client?token=" + URLEncoder.encode(apiKey, "UTF-8");
        return http.newWebSocket(new Request.Builder().url(url).build(), listener);
    }
    public void shutdown() {
        http.dispatcher().executorService().shutdown();
    }
}