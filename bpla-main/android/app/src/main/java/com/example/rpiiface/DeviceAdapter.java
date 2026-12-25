package com.example.rpiiface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
public class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.VH> {
    public interface OnSet {
        void set(String deviceId, String target, boolean on);
    }
    private static final String COLOR_ORANGE = "#FF5500";
    private static final String COLOR_DARK = "#262626";
    private static final String COLOR_GREEN = "#00E676";
    private static final String COLOR_RED = "#FF3B30";
    private static final String COLOR_GRAY = "#8C8C8C";
    private static final String COLOR_WHITE = "#FFFFFF";
    private static final String COLOR_BLACK = "#1A1A1A";
    private final List<Device> items = new ArrayList<>();
    private final OnSet listener;
    public DeviceAdapter(OnSet listener) {
        this.listener = listener;
    }
    public void submit(List<Device> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }
    static class VH extends RecyclerView.ViewHolder {
        final TextView tvId, tvStatus, tvBattery, tvAltitude, tvWeight;
        final Button btnTakeoffLand, btnDrop;
        final TextView tvInfo;
        final SwitchCompat swRelay, swLed;
        VH(View v) {
            super(v);
            tvId = v.findViewById(R.id.tvId);
            tvStatus = v.findViewById(R.id.tvStatus);
            tvBattery = v.findViewById(R.id.tvBattery);
            tvAltitude = v.findViewById(R.id.tvAltitude);
            tvWeight = v.findViewById(R.id.tvWeight);
            btnTakeoffLand = v.findViewById(R.id.btnTakeoffLand);
            btnDrop = v.findViewById(R.id.btnDrop);

            tvInfo = v.findViewById(R.id.tvInfo);
            swRelay = v.findViewById(R.id.swRelay);
            swLed = v.findViewById(R.id.swLed);
        }
    }
    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_device, parent, false));
    }
    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        final Device d = items.get(position);
        h.tvId.setText("Дроны Kolibri: " + d.id);
        String bat = d.hum == null ? "—" : String.format(Locale.US, "%.0f %%", d.hum);
        h.tvBattery.setText(bat);
        String alt = d.pot == null ? "0 м" : d.pot + " м";
        h.tvAltitude.setText(alt);
        double weight = (d.weight == null) ? 0.0 : d.weight;
        h.tvWeight.setText(String.format(Locale.US, "%.2f кг", weight));
        if (weight > 1.0) {
            h.tvWeight.setTextColor(Color.parseColor(COLOR_RED));
        } else {
            h.tvWeight.setTextColor(Color.parseColor(COLOR_WHITE));
        }
        if (d.led) {
            h.tvStatus.setText("В воздухе");
            h.tvStatus.setTextColor(Color.parseColor(COLOR_GREEN));
            h.btnTakeoffLand.setText("ПОСАДКА");
            h.btnTakeoffLand.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor(COLOR_DARK)));
            h.btnTakeoffLand.setTextColor(Color.parseColor(COLOR_WHITE));
        } else {
            h.tvStatus.setText("На земле");
            h.tvStatus.setTextColor(Color.parseColor(COLOR_GRAY));
            h.btnTakeoffLand.setText("ВЗЛЕТ");
            h.btnTakeoffLand.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor(COLOR_ORANGE)));
            h.btnTakeoffLand.setTextColor(Color.parseColor(COLOR_BLACK));
        }
        if (!d.online) {
            h.btnTakeoffLand.setEnabled(false);
            h.btnDrop.setEnabled(false);
        } else if (!d.led && weight > 1.0) {
            h.btnTakeoffLand.setEnabled(false);
            h.btnTakeoffLand.setText("ПЕРЕГРУЗ");
            h.btnTakeoffLand.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor(COLOR_DARK)));
            h.btnTakeoffLand.setTextColor(Color.parseColor(COLOR_GRAY));
        } else {
            h.btnTakeoffLand.setEnabled(true);
        }
        if (d.relay && d.online) {
            h.btnDrop.setEnabled(true);
            h.btnDrop.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor(COLOR_ORANGE)));
            h.btnDrop.setTextColor(Color.parseColor(COLOR_BLACK));
            h.btnDrop.setText("СБРОСИТЬ ГРУЗ");
        } else {
            h.btnDrop.setEnabled(false);
            h.btnDrop.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor(COLOR_DARK)));
            h.btnDrop.setTextColor(Color.parseColor(COLOR_GRAY));
            h.btnDrop.setText("ГРУЗА НЕТ");
        }
        h.btnTakeoffLand.setOnClickListener(v -> {
            if (d.led) {
                listener.set(d.id, "land", false);
            } else {
                listener.set(d.id, "takeoff", true);
            }
        });
        h.btnDrop.setOnClickListener(v -> {
            listener.set(d.id, "drop", true);
        });
    }
    @Override
    public int getItemCount() {
        return items.size();
    }
}