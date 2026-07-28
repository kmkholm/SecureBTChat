package com.drtawfik.securebtchat;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Map;

@SuppressLint("MissingPermission")
public class MainActivity extends AppCompatActivity implements BluetoothChatService.Listener {

    private BluetoothAdapter btAdapter;
    private DeviceAdapter deviceAdapter;
    private TextView txtStatus;
    private View emptyView;
    private boolean chatOpened = false;

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), this::onPermissionsResult);

    private final ActivityResultLauncher<Intent> enableBtLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> refreshDevices());

    private final ActivityResultLauncher<Intent> discoverableLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                BluetoothChatService.get().startHost(btAdapter);
                openChat();
            });

    private final BroadcastReceiver foundReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (BluetoothDevice.ACTION_FOUND.equals(intent.getAction())) {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device != null) {
                    deviceAdapter.addDevice(device);
                    updateEmpty();
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        BluetoothChatService.get().init(this);

        txtStatus = findViewById(R.id.txtStatus);
        emptyView = findViewById(R.id.emptyView);
        Button btnHost = findViewById(R.id.btnHost);
        Button btnScan = findViewById(R.id.btnScan);
        Button btnChats = findViewById(R.id.btnChats);
        btnChats.setOnClickListener(v ->
                startActivity(new Intent(this, ConversationListActivity.class)));
        RecyclerView list = findViewById(R.id.listDevices);

        deviceAdapter = new DeviceAdapter(this::onDeviceClicked);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(deviceAdapter);

        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        btAdapter = bm != null ? bm.getAdapter() : null;
        if (btAdapter == null) {
            txtStatus.setText(R.string.no_bluetooth);
            btnHost.setEnabled(false);
            btnScan.setEnabled(false);
            return;
        }

        btnHost.setOnClickListener(v -> startHosting());
        btnScan.setOnClickListener(v -> startScan());

        ContextCompat.registerReceiver(this, foundReceiver,
                new IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED);

        permissionLauncher.launch(requiredPermissions());
    }

    private void updateEmpty() {
        emptyView.setVisibility(deviceAdapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN};
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private boolean hasPermissions() {
        for (String p : requiredPermissions()) {
            if (ActivityCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void onPermissionsResult(Map<String, Boolean> result) {
        if (!hasPermissions()) {
            txtStatus.setText(R.string.need_permissions);
            return;
        }
        SharedPreferences sp = getSharedPreferences(App.PREFS, MODE_PRIVATE);
        String saved = sp.getString(App.KEY_NAME, null);
        if (saved != null) {
            BluetoothChatService.get().setMyName(saved);
        } else {
            String name = null;
            try {
                name = btAdapter.getName();
            } catch (SecurityException ignored) {
            }
            BluetoothChatService.get().setMyName(name != null ? name : Build.MODEL);
        }

        if (!btAdapter.isEnabled()) {
            enableBtLauncher.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
        } else {
            refreshDevices();
        }
    }

    private void refreshDevices() {
        if (!hasPermissions() || btAdapter == null || !btAdapter.isEnabled()) return;
        txtStatus.setText(R.string.status_ready);
        deviceAdapter.clear();
        try {
            for (BluetoothDevice d : btAdapter.getBondedDevices()) deviceAdapter.addDevice(d);
        } catch (SecurityException ignored) {
        }
        updateEmpty();
    }

    private void startScan() {
        if (!hasPermissions()) {
            permissionLauncher.launch(requiredPermissions());
            return;
        }
        refreshDevices();
        try {
            if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery();
            btAdapter.startDiscovery();
            txtStatus.setText(R.string.status_scanning);
        } catch (SecurityException e) {
            Toast.makeText(this, R.string.need_permissions, Toast.LENGTH_SHORT).show();
        }
    }

    private void startHosting() {
        if (!hasPermissions()) {
            permissionLauncher.launch(requiredPermissions());
            return;
        }
        Intent discoverable = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        discoverable.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
        discoverableLauncher.launch(discoverable);
    }

    private void onDeviceClicked(BluetoothDevice device) {
        if (!hasPermissions()) return;
        txtStatus.setText(getString(R.string.status_connecting));
        chatOpened = false;
        BluetoothChatService.get().connectTo(btAdapter, device);
    }

    private void openChat() {
        chatOpened = true;
        startActivity(new Intent(this, ChatActivity.class));
    }

    // ---- service listener ----

    @Override
    public void onPeersChanged() {
        if (!chatOpened && !BluetoothChatService.get().getPeers().isEmpty()) {
            openChat();
        }
    }

    @Override
    public void onChatMessage(ChatMessage m) {
        if (m.kind == ChatMessage.Kind.SYSTEM) txtStatus.setText(m.text);
    }

    @Override
    protected void onResume() {
        super.onResume();
        BluetoothChatService.get().setListener(this);
        chatOpened = false;
        App.purgeExpired(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(foundReceiver);
        } catch (IllegalArgumentException ignored) {
        }
    }

    // ---- menu ----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_settings) {
            showSettings();
            return true;
        } else if (id == R.id.action_about) {
            showAbout();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- settings dialog: name, language, theme ----

    private void showSettings() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null);
        EditText editName = v.findViewById(R.id.editName);
        RadioGroup groupLang = v.findViewById(R.id.groupLanguage);
        RadioGroup groupTheme = v.findViewById(R.id.groupTheme);
        android.widget.CheckBox checkHistory = v.findViewById(R.id.checkHistory);
        RadioGroup groupAutoDelete = v.findViewById(R.id.groupAutoDelete);
        TextView btnClearHistory = v.findViewById(R.id.btnClearHistory);

        SharedPreferences sp = getSharedPreferences(App.PREFS, MODE_PRIVATE);
        editName.setText(BluetoothChatService.get().getMyName());
        checkHistory.setChecked(sp.getBoolean(App.KEY_SAVE_HISTORY, true));

        String ad = sp.getString(App.KEY_AUTODELETE, "off");
        if ("1m".equals(ad)) groupAutoDelete.check(R.id.adMinute);
        else if ("1h".equals(ad)) groupAutoDelete.check(R.id.adHour);
        else if ("1d".equals(ad)) groupAutoDelete.check(R.id.adDay);
        else if ("1w".equals(ad)) groupAutoDelete.check(R.id.adWeek);
        else groupAutoDelete.check(R.id.adOff);
        btnClearHistory.setOnClickListener(b ->
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.clear_history)
                        .setMessage(R.string.clear_history_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.delete, (d2, w2) -> {
                            ChatStore.get(this).clearAll();
                            Toast.makeText(this, R.string.history_cleared, Toast.LENGTH_SHORT).show();
                        })
                        .show());

        LocaleListCompat locales = AppCompatDelegate.getApplicationLocales();
        String lang = locales.isEmpty() || locales.get(0) == null ? "system" : locales.get(0).getLanguage();
        if ("ar".equals(lang)) groupLang.check(R.id.langAr);
        else if ("en".equals(lang)) groupLang.check(R.id.langEn);
        else groupLang.check(R.id.langSystem);

        String theme = sp.getString(App.KEY_THEME, "system");
        if ("light".equals(theme)) groupTheme.check(R.id.themeLight);
        else if ("dark".equals(theme)) groupTheme.check(R.id.themeDark);
        else groupTheme.check(R.id.themeSystem);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.action_settings)
                .setView(v)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String name = editName.getText().toString().trim();
                    if (!name.isEmpty()) {
                        sp.edit().putString(App.KEY_NAME, name).apply();
                        BluetoothChatService.get().setMyName(name);
                    }
                    sp.edit().putBoolean(App.KEY_SAVE_HISTORY, checkHistory.isChecked()).apply();

                    int adId = groupAutoDelete.getCheckedRadioButtonId();
                    String newAd = adId == R.id.adMinute ? "1m"
                            : adId == R.id.adHour ? "1h"
                            : adId == R.id.adDay ? "1d"
                            : adId == R.id.adWeek ? "1w" : "off";
                    sp.edit().putString(App.KEY_AUTODELETE, newAd).apply();
                    App.purgeExpired(this);

                    String newTheme = groupTheme.getCheckedRadioButtonId() == R.id.themeLight ? "light"
                            : groupTheme.getCheckedRadioButtonId() == R.id.themeDark ? "dark" : "system";
                    sp.edit().putString(App.KEY_THEME, newTheme).apply();
                    App.applyTheme(newTheme);

                    int langId = groupLang.getCheckedRadioButtonId();
                    if (langId == R.id.langAr) {
                        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("ar"));
                    } else if (langId == R.id.langEn) {
                        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"));
                    } else {
                        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
                    }
                })
                .show();
    }

    private void showAbout() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.about_title)
                .setMessage(getString(R.string.about_message))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }
}
