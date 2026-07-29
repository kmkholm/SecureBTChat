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

    private final ActivityResultLauncher<com.journeyapps.barcodescanner.ScanOptions> qrScanLauncher =
            registerForActivityResult(new com.journeyapps.barcodescanner.ScanContract(), result -> {
                if (result.getContents() != null) handleScannedQr(result.getContents());
            });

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
        Button btnWifiHost = findViewById(R.id.btnWifiHost);
        Button btnWifiJoin = findViewById(R.id.btnWifiJoin);
        btnWifiHost.setOnClickListener(v -> startWifiHosting());
        btnWifiJoin.setOnClickListener(v -> joinWifi());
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

    // ---- Wi-Fi / hotspot ----

    private void startWifiHosting() {
        String ip = com.drtawfik.securebtchat.net.WifiTransport.localIpv4();
        String msg = getString(R.string.wifi_host_explain,
                ip != null ? ip : getString(R.string.wifi_no_ip));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.wifi_host)
                .setMessage(msg)
                .setNeutralButton(R.string.wifi_hotspot, (d, w) -> createHotspotThenHost())
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.wifi_start, (d, w) -> beginWifiHost())
                .show();
    }

    private void beginWifiHost() {
        BluetoothChatService.get().startWifiHost();
        showHostQr();
    }

    private void showHostQr() {
        String ip = com.drtawfik.securebtchat.net.WifiTransport.localIpv4();
        if (ip == null) {
            openChat();
            return;
        }
        String payload = QrUtil.buildWifiPayload(ip, BluetoothChatService.WIFI_PORT,
                BluetoothChatService.get().getMyName());
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_qr, null);
        android.widget.ImageView img = v.findViewById(R.id.imgQr);
        TextView info = v.findViewById(R.id.txtQrInfo);
        android.graphics.Bitmap bmp = QrUtil.generate(payload, 600);
        if (bmp != null) img.setImageBitmap(bmp);
        info.setText(getString(R.string.qr_host_info, ip));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.qr_host_title)
                .setView(v)
                .setCancelable(false)
                .setPositiveButton(R.string.wifi_open_chat, (d, w) -> openChat())
                .show();
    }

    private void createHotspotThenHost() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 42);
            Toast.makeText(this, R.string.wifi_need_location, Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, R.string.wifi_hotspot_starting, Toast.LENGTH_SHORT).show();
        BluetoothChatService.get().wifi().startHotspot(new com.drtawfik.securebtchat.net.WifiTransport.Hotspot() {
            @Override
            public void onStarted(String ssid, String password) {
                runOnUiThread(() -> new MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle(R.string.wifi_hotspot_ready)
                        .setMessage(getString(R.string.wifi_hotspot_info, ssid, password))
                        .setCancelable(false)
                        .setPositiveButton(R.string.wifi_start, (d, w) -> beginWifiHost())
                        .show());
            }

            @Override
            public void onStopped() {
            }

            @Override
            public void onError(String m) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        getString(R.string.wifi_hotspot_failed, m), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void joinWifi() {
        String[] options = {
                getString(R.string.qr_scan),
                getString(R.string.wifi_search),
                getString(R.string.wifi_enter_ip)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.wifi_join)
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        scanQr();
                    } else if (which == 1) {
                        chatOpened = false;
                        BluetoothChatService.get().connectWifiAuto();
                        openChat();
                    } else {
                        promptWifiIp();
                    }
                })
                .show();
    }

    private void scanQr() {
        com.journeyapps.barcodescanner.ScanOptions options =
                new com.journeyapps.barcodescanner.ScanOptions();
        options.setDesiredBarcodeFormats(com.journeyapps.barcodescanner.ScanOptions.QR_CODE);
        options.setPrompt(getString(R.string.qr_scan_prompt));
        options.setBeepEnabled(false);
        options.setOrientationLocked(false);
        qrScanLauncher.launch(options);
    }

    private void handleScannedQr(String contents) {
        QrUtil.WifiTarget t = QrUtil.parseWifiPayload(contents);
        if (t == null) {
            Toast.makeText(this, R.string.qr_invalid, Toast.LENGTH_LONG).show();
            return;
        }
        chatOpened = false;
        BluetoothChatService.get().connectWifi(t.host, t.port, t.name != null ? t.name : t.host);
        openChat();
    }

    private void promptWifiIp() {
        final EditText input = new EditText(this);
        input.setHint("192.168.x.x");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.wifi_enter_ip)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.wifi_connect, (d, w) -> {
                    String ip = input.getText().toString().trim();
                    if (!ip.isEmpty()) {
                        chatOpened = false;
                        BluetoothChatService.get().connectWifi(ip, BluetoothChatService.WIFI_PORT, ip);
                        openChat();
                    }
                })
                .show();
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
        if (LockManager.needsUnlock(this)) {
            startActivity(new Intent(this, LockActivity.class));
        }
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
        android.widget.CheckBox checkAppLock = v.findViewById(R.id.checkAppLock);
        TextView btnChangePin = v.findViewById(R.id.btnChangePin);

        SharedPreferences sp = getSharedPreferences(App.PREFS, MODE_PRIVATE);
        editName.setText(BluetoothChatService.get().getMyName());
        checkHistory.setChecked(sp.getBoolean(App.KEY_SAVE_HISTORY, true));

        // Reflect current state. Use setOnClickListener (fires only on real taps,
        // never on programmatic setChecked) so the toggle is always reliable.
        checkAppLock.setChecked(LockManager.isAppLockSet(this));
        btnChangePin.setVisibility(LockManager.isAppLockSet(this) ? View.VISIBLE : View.GONE);
        checkAppLock.setOnClickListener(b -> {
            if (checkAppLock.isChecked()) {
                promptSetAppLock(checkAppLock, btnChangePin);
            } else {
                confirmRemoveAppLock(checkAppLock, btnChangePin);
            }
        });
        btnChangePin.setOnClickListener(b -> promptChangePin());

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

    private EditText pinField() {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(R.string.lock_hint);
        return input;
    }

    private void promptSetAppLock(android.widget.CheckBox check, View changeBtn) {
        final EditText input = pinField();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.app_lock_set)
                .setMessage(R.string.app_lock_explain)
                .setView(input)
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (d, w) -> check.setChecked(false))
                .setPositiveButton(R.string.save, (d, w) -> {
                    String pin = input.getText().toString().trim();
                    if (pin.length() >= 4) {
                        LockManager.setAppLock(this, pin);
                        check.setChecked(true);
                        changeBtn.setVisibility(View.VISIBLE);
                        Toast.makeText(this, R.string.app_lock_on, Toast.LENGTH_SHORT).show();
                    } else {
                        check.setChecked(false);
                        Toast.makeText(this, R.string.app_lock_too_short, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void confirmRemoveAppLock(android.widget.CheckBox check, View changeBtn) {
        final EditText input = pinField();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.app_lock_remove)
                .setMessage(R.string.app_lock_confirm_current)
                .setView(input)
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (d, w) -> check.setChecked(true))
                .setPositiveButton(R.string.app_lock_remove, (d, w) -> {
                    if (LockManager.checkAppLock(this, input.getText().toString())) {
                        LockManager.clearAppLock(this);
                        check.setChecked(false);
                        changeBtn.setVisibility(View.GONE);
                        Toast.makeText(this, R.string.app_lock_off, Toast.LENGTH_SHORT).show();
                    } else {
                        check.setChecked(true);
                        Toast.makeText(this, R.string.lock_wrong, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void promptChangePin() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_change_pin, null);
        EditText current = v.findViewById(R.id.editCurrentPin);
        EditText next = v.findViewById(R.id.editNewPin);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.app_lock_change)
                .setView(v)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    if (!LockManager.checkAppLock(this, current.getText().toString())) {
                        Toast.makeText(this, R.string.lock_wrong, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String pin = next.getText().toString().trim();
                    if (pin.length() >= 4) {
                        LockManager.setAppLock(this, pin);
                        Toast.makeText(this, R.string.app_lock_changed, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, R.string.app_lock_too_short, Toast.LENGTH_SHORT).show();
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
