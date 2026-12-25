package com.example.rpiiface;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
public class MainActivity extends AppCompatActivity {
    private MainViewModel vm;
    private RecyclerView rvDevices, rvEvents;
    private TextView tvConn, tvError, tvEmpty;
    private Button btnTabDevices, btnTabEvents;
    private boolean devicesTab = true;
    private int deviceCount = 0;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        vm = new ViewModelProvider(this).get(MainViewModel.class);
        rvDevices = findViewById(R.id.rvDevices);
        rvEvents = findViewById(R.id.rvEvents);
        tvConn = findViewById(R.id.tvConn);
        tvError = findViewById(R.id.tvError);
        tvEmpty = findViewById(R.id.tvEmpty);
        btnTabDevices = findViewById(R.id.btnTabDevices);
        btnTabEvents = findViewById(R.id.btnTabEvents);
        final DeviceAdapter devAdapter = new DeviceAdapter((id, target, on) -> vm.setOutput(id, target, on));
        final EventAdapter evAdapter = new EventAdapter();
        rvDevices.setLayoutManager(new LinearLayoutManager(this));
        rvDevices.setAdapter(devAdapter);
        rvEvents.setLayoutManager(new LinearLayoutManager(this));
        rvEvents.setAdapter(evAdapter);
        btnTabDevices.setOnClickListener(v -> showTab(true));
        btnTabEvents.setOnClickListener(v -> showTab(false));
        findViewById(R.id.btnRefresh).setOnClickListener(v -> vm.refresh());
        findViewById(R.id.btnSettings).setOnClickListener(v -> showSettings());
        vm.devices.observe(this, list -> {
            deviceCount = list.size();
            devAdapter.submit(list);
            showTab(devicesTab);
        });
        vm.events.observe(this, evAdapter::submit);
        vm.connected.observe(this, ok -> {
            int color = ContextCompat.getColor(MainActivity.this, ok ? R.color.accent_green : R.color.accent_red);
            tvConn.setTextColor(color);
            tvConn.setText(ok ? "● Подключено" : "● Подключение...");
        });

        vm.error.observe(this, msg -> {
            tvError.setText(msg);
            tvError.setVisibility(msg == null || msg.isEmpty() ? View.GONE : View.VISIBLE);
        });
        showTab(true);
    }

    private void showTab(boolean devices) {
        devicesTab = devices;

        // Переключаем видимость списков
        rvDevices.setVisibility(devices ? View.VISIBLE : View.GONE);
        rvEvents.setVisibility(devices ? View.GONE : View.VISIBLE);

        // Показываем заглушку, если дронов нет
        tvEmpty.setVisibility(devices && deviceCount == 0 ? View.VISIBLE : View.GONE);

        // Визуальное выделение активной вкладки (в стиле нового дизайна)
        if (devices) {
            btnTabDevices.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_orange)));
            btnTabDevices.setTextColor(ContextCompat.getColor(this, R.color.bg_dark));

            btnTabEvents.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_dark)));
            btnTabEvents.setTextColor(ContextCompat.getColor(this, R.color.text_white));
        } else {
            btnTabEvents.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_orange)));
            btnTabEvents.setTextColor(ContextCompat.getColor(this, R.color.bg_dark));

            btnTabDevices.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_dark)));
            btnTabDevices.setTextColor(ContextCompat.getColor(this, R.color.text_white));
        }
    }
    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        final EditText etUrl = new EditText(this);
        etUrl.setHint("Адрес сервера (например, http://192.168.1.50:8000)");
        etUrl.setText(vm.getBaseUrl());
        etUrl.setSingleLine(true);
        final EditText etKey = new EditText(this);
        etKey.setHint("API-ключ");
        etKey.setText(vm.getApiKey());
        etKey.setSingleLine(true);
        box.addView(etUrl);
        box.addView(etKey);
        new AlertDialog.Builder(this)
                .setTitle("Настройки подключения")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    vm.saveSettings(etUrl.getText().toString().trim(), etKey.getText().toString().trim());
                    showTab(devicesTab); // Перерисовываем интерфейс после сохранения
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}