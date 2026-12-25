package com.example.rpiiface;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
public class EventAdapter extends RecyclerView.Adapter<EventAdapter.VH> {
    private final List<EventItem> items = new ArrayList<>();
    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    public void submit(List<EventItem> list) {
        items.clear(); items.addAll(list); notifyDataSetChanged();
    }
    public static class VH extends RecyclerView.ViewHolder {
        final TextView tv;
        public VH(TextView v) { super(v); tv = v; }
    }
    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH((TextView) LayoutInflater.from(parent.getContext()).inflate(R.layout.item_event, parent, false));
    }
    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        EventItem e = items.get(position);
        h.tv.setText(fmt.format(new Date((long) (e.ts * 1000))) + "  [" + e.dev + "] " + e.msg);
        int color;
        if (e.level.equals("error")) color = Color.parseColor("#C62828");
        else if (e.level.equals("warning")) color = Color.parseColor("#EF6C00");
        else color = Color.parseColor("#424242");
        h.tv.setTextColor(color);
    }
    @Override
    public int getItemCount() { return items.size(); }
}