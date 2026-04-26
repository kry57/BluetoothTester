package com.bluetooth.test;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {

    // Standard SPP UUID used by most Bluetooth modules (HC-05, HC-06, etc.)
    private static final UUID BT_UUID =
            UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private static final int REQUEST_ENABLE_BT = 1;
    private static final int REQUEST_PERMISSIONS = 2;

    // UI
    private Spinner spinnerDevices;
    private TextView tvStatus, tvReceived;
    private ScrollView scrollReceived;
    private Button btnConnect, btnDisconnect, btnSendYes, btnSendCustom, btnClear;
    private EditText etCustomMsg;

    // Bluetooth
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothSocket btSocket;
    private OutputStream outputStream;
    private InputStream inputStream;
    private Thread readThread;
    private boolean isConnected = false;

    // Paired devices list
    private List<BluetoothDevice> pairedDeviceList = new ArrayList<>();

    // Handler to update UI from background thread
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Bind views
        spinnerDevices  = findViewById(R.id.spinnerDevices);
        tvStatus        = findViewById(R.id.tvStatus);
        tvReceived      = findViewById(R.id.tvReceived);
        scrollReceived  = findViewById(R.id.scrollReceived);
        btnConnect      = findViewById(R.id.btnConnect);
        btnDisconnect   = findViewById(R.id.btnDisconnect);
        btnSendYes      = findViewById(R.id.btnSendYes);
        btnSendCustom   = findViewById(R.id.btnSendCustom);
        btnClear        = findViewById(R.id.btnClear);
        etCustomMsg     = findViewById(R.id.etCustomMsg);

        // Get Bluetooth adapter
        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        if (bluetoothAdapter == null) {
            toast("This device does not support Bluetooth!");
            finish();
            return;
        }

        // Request permissions and setup
        requestPermissionsIfNeeded();

        // Button listeners
        btnConnect.setOnClickListener(v -> connectToDevice());
        btnDisconnect.setOnClickListener(v -> disconnect());
        btnSendYes.setOnClickListener(v -> sendData("YES\n"));
        btnSendCustom.setOnClickListener(v -> {
            String msg = etCustomMsg.getText().toString().trim();
            if (!msg.isEmpty()) {
                sendData(msg + "\n");
                etCustomMsg.setText("");
            }
        });
        btnClear.setOnClickListener(v -> tvReceived.setText(""));
    }

    // ─── Permissions ──────────────────────────────────────────────

    private void requestPermissionsIfNeeded() {
        List<String> perms = new ArrayList<>();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this,
                    Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (ContextCompat.checkSelfPermission(this,
                    Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.BLUETOOTH_SCAN);
            }
        } else {
            if (ContextCompat.checkSelfPermission(this,
                    Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }

        if (!perms.isEmpty()) {
            ActivityCompat.requestPermissions(this,
                    perms.toArray(new String[0]), REQUEST_PERMISSIONS);
        } else {
            initBluetooth();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSIONS) {
            boolean allGranted = true;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            }
            if (allGranted) initBluetooth();
            else toast("Permissions denied. Bluetooth won't work.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ENABLE_BT) {
            if (resultCode == Activity.RESULT_OK) loadPairedDevices();
            else toast("Bluetooth is required.");
        }
    }

    // ─── Bluetooth Init ───────────────────────────────────────────

    private void initBluetooth() {
        if (!bluetoothAdapter.isEnabled()) {
            Intent enableBtIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            startActivityForResult(enableBtIntent, REQUEST_ENABLE_BT);
        } else {
            loadPairedDevices();
        }
    }

    @SuppressWarnings("MissingPermission")
    private void loadPairedDevices() {
        pairedDeviceList.clear();
        Set<BluetoothDevice> paired = bluetoothAdapter.getBondedDevices();
        List<String> names = new ArrayList<>();

        if (paired != null && !paired.isEmpty()) {
            for (BluetoothDevice d : paired) {
                pairedDeviceList.add(d);
                names.add(d.getName() + "\n" + d.getAddress());
            }
        } else {
            names.add("No paired devices found");
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerDevices.setAdapter(adapter);
    }

    // ─── Connect ─────────────────────────────────────────────────

    @SuppressWarnings("MissingPermission")
    private void connectToDevice() {
        if (pairedDeviceList.isEmpty()) {
            toast("No paired devices. Pair a device in Bluetooth settings first.");
            return;
        }

        int index = spinnerDevices.getSelectedItemPosition();
        if (index < 0 || index >= pairedDeviceList.size()) {
            toast("Please select a device.");
            return;
        }

        BluetoothDevice device = pairedDeviceList.get(index);
        setStatus("Connecting to " + device.getName() + "...", "#FFA500");
        btnConnect.setEnabled(false);

        new Thread(() -> {
            try {
                btSocket = device.createRfcommSocketToServiceRecord(BT_UUID);
                bluetoothAdapter.cancelDiscovery();
                btSocket.connect();

                outputStream = btSocket.getOutputStream();
                inputStream  = btSocket.getInputStream();
                isConnected  = true;

                uiHandler.post(() -> {
                    setStatus("● Connected to " + device.getName(), "#4CAF50");
                    btnDisconnect.setEnabled(true);
                    btnConnect.setEnabled(true);
                    appendReceived("[Connected to " + device.getName() + "]\n");
                });

                startReadThread();

            } catch (IOException e) {
                isConnected = false;
                uiHandler.post(() -> {
                    setStatus("● Connection Failed", "#FF6B6B");
                    btnConnect.setEnabled(true);
                    toast("Failed: " + e.getMessage());
                });
                tryClose(btSocket);
            }
        }).start();
    }

    // ─── Read Thread ──────────────────────────────────────────────

    private void startReadThread() {
        readThread = new Thread(() -> {
            byte[] buffer = new byte[1024];
            int bytes;

            while (isConnected) {
                try {
                    bytes = inputStream.read(buffer);
                    if (bytes > 0) {
                        String received = new String(buffer, 0, bytes);
                        uiHandler.post(() -> appendReceived(received));
                    }
                } catch (IOException e) {
                    if (isConnected) {
                        isConnected = false;
                        uiHandler.post(() -> {
                            setStatus("● Disconnected (lost connection)", "#FF6B6B");
                            btnDisconnect.setEnabled(false);
                            btnConnect.setEnabled(true);
                            appendReceived("[Connection lost]\n");
                        });
                    }
                    break;
                }
            }
        });
        readThread.start();
    }

    // ─── Send ─────────────────────────────────────────────────────

    private void sendData(String text) {
        if (!isConnected || outputStream == null) {
            toast("Not connected!");
            return;
        }
        new Thread(() -> {
            try {
                outputStream.write(text.getBytes());
                outputStream.flush();
                uiHandler.post(() ->
                        appendReceived("[SENT] → " + text.trim() + "\n"));
            } catch (IOException e) {
                uiHandler.post(() -> toast("Send failed: " + e.getMessage()));
            }
        }).start();
    }

    // ─── Disconnect ───────────────────────────────────────────────

    private void disconnect() {
        isConnected = false;
        tryClose(btSocket);
        btSocket = null;
        outputStream = null;
        inputStream = null;

        setStatus("● Disconnected", "#FF6B6B");
        btnDisconnect.setEnabled(false);
        btnConnect.setEnabled(true);
        appendReceived("[Disconnected]\n");
    }

    // ─── Helpers ──────────────────────────────────────────────────

    private void setStatus(String msg, String hexColor) {
        tvStatus.setText(msg);
        tvStatus.setTextColor(android.graphics.Color.parseColor(hexColor));
    }

    private void appendReceived(String text) {
        tvReceived.append(text);
        scrollReceived.post(() ->
                scrollReceived.fullScroll(View.FOCUS_DOWN));
    }

    private void tryClose(BluetoothSocket socket) {
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        disconnect();
    }
}
