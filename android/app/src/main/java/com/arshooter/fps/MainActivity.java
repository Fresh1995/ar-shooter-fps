package com.arshooter.fps;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class MainActivity extends BridgeActivity {
    private static final UUID APP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private BluetoothAdapter btAdapter;
    private BluetoothServerSocket serverSocket;
    private BluetoothSocket activeSocket;
    private OutputStream outStream;
    private volatile boolean isRunning = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        btAdapter = BluetoothAdapter.getDefaultAdapter();
        requestAllPermissions();

        this.bridge.getWebView().getSettings().setJavaScriptEnabled(true);
        this.bridge.getWebView().addJavascriptInterface(new BluetoothJSInterface(), "NearbyBridge");
        this.bridge.getWebView().setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                request.grant(request.getResources());
            }
        });
    }

    private void requestAllPermissions() {
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.CAMERA);
        perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN);
            perms.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            perms.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), 101);
    }

    private void sendToWeb(String jsCode) {
        runOnUiThread(() -> this.bridge.getWebView().evaluateJavascript(jsCode, null));
    }

    private void closeConnections() {
        isRunning = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (Exception ignored) {}
        try { if (activeSocket != null) activeSocket.close(); } catch (Exception ignored) {}
    }

    private void startListening(BluetoothSocket socket) {
        activeSocket = socket;
        isRunning = true;
        new Thread(() -> {
            try {
                outStream = socket.getOutputStream();
                InputStream inStream = socket.getInputStream();
                sendToWeb("window.onNearbyConnected()");
                byte[] buffer = new byte[1024];
                StringBuilder sb = new StringBuilder();
                while (isRunning) {
                    int bytes = inStream.read(buffer);
                    if (bytes == -1) break;
                    sb.append(new String(buffer, 0, bytes, StandardCharsets.UTF_8));
                    int idx;
                    while ((idx = sb.indexOf("\n")) != -1) {
                        String line = sb.substring(0, idx).trim();
                        sb.delete(0, idx + 1);
                        if (!line.isEmpty()) {
                            sendToWeb("window.onNearbyMessage(" + line + ")");
                        }
                    }
                }
            } catch (Exception e) {
                if (isRunning) sendToWeb("window.onNearbyDisconnected()");
            }
        }).start();
    }

    public class BluetoothJSInterface {
        @SuppressLint("MissingPermission")
        @JavascriptInterface
        public void hostGame(String roomCode) {
            closeConnections();
            if (btAdapter == null || !btAdapter.isEnabled()) {
                sendToWeb("window.onNearbyStatus('Enciende el Bluetooth primero')");
                return;
            }
            new Thread(() -> {
                try {
                    serverSocket = btAdapter.listenUsingRfcommWithServiceRecord("ARShooterFPS", APP_UUID);
                    sendToWeb("window.onNearbyStatus('Sala Bluetooth abierta. Esperando al rival...')");
                    BluetoothSocket socket = serverSocket.accept();
                    serverSocket.close();
                    startListening(socket);
                } catch (Exception e) {
                    sendToWeb("window.onNearbyStatus('Error al crear: " + e.getMessage() + "')");
                }
            }).start();
        }

        @SuppressLint("MissingPermission")
        @JavascriptInterface
        public void joinGame(String roomCode) {
            closeConnections();
            if (btAdapter == null || !btAdapter.isEnabled()) {
                sendToWeb("window.onNearbyStatus('Enciende el Bluetooth primero')");
                return;
            }
            new Thread(() -> {
                Set<BluetoothDevice> pairedDevices = btAdapter.getBondedDevices();
                if (pairedDevices == null || pairedDevices.isEmpty()) {
                    sendToWeb("window.onNearbyStatus('Vincula primero el otro teléfono en Ajustes > Bluetooth')");
                    return;
                }
                sendToWeb("window.onNearbyStatus('Buscando sala entre teléfonos vinculados...')");
                for (BluetoothDevice device : pairedDevices) {
                    try {
                        btAdapter.cancelDiscovery();
                        BluetoothSocket socket = device.createRfcommSocketToServiceRecord(APP_UUID);
                        socket.connect();
                        startListening(socket);
                        return;
                    } catch (Exception ignored) {}
                }
                sendToWeb("window.onNearbyStatus('No se encontró sala abierta. Asegúrate de que el rival tocó CREAR SALA')");
            }).start();
        }

        @JavascriptInterface
        public void sendJson(String jsonStr) {
            new Thread(() -> {
                try {
                    if (outStream != null) {
                        outStream.write((jsonStr + "\n").getBytes(StandardCharsets.UTF_8));
                        outStream.flush();
                    }
                } catch (Exception ignored) {}
            }).start();
        }
    }
}
