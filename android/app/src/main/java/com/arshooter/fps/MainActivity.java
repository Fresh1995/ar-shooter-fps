package com.arshooter.fps;

import android.Manifest;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import com.getcapacitor.BridgeActivity;
import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends BridgeActivity {
    private static final String SERVICE_ID = "com.arshooter.fps.nearby";
    private String opponentEndpointId = null;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestAllPermissions();

        this.bridge.getWebView().getSettings().setJavaScriptEnabled(true);
        this.bridge.getWebView().addJavascriptInterface(new NearbyJSInterface(), "NearbyBridge");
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        }
        ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), 101);
    }

    private void sendToWeb(String jsCode) {
        runOnUiThread(() -> this.bridge.getWebView().evaluateJavascript(jsCode, null));
    }

    private final PayloadCallback payloadCallback = new PayloadCallback() {
        @Override
        public void onPayloadReceived(@NonNull String endpointId, @NonNull Payload payload) {
            if (payload.getType() == Payload.Type.BYTES && payload.asBytes() != null) {
                String msg = new String(payload.asBytes(), StandardCharsets.UTF_8);
                sendToWeb("window.onNearbyMessage(" + msg + ")");
            }
        }
        @Override
        public void onPayloadTransferUpdate(@NonNull String endpointId, @NonNull PayloadTransferUpdate update) {}
    };

    private final ConnectionLifecycleCallback connectionLifecycleCallback = new ConnectionLifecycleCallback() {
        @Override
        public void onConnectionInitiated(@NonNull String endpointId, @NonNull ConnectionInfo info) {
            Nearby.getConnectionsClient(MainActivity.this).acceptConnection(endpointId, payloadCallback);
            sendToWeb("window.onNearbyStatus('Conectando con rival...')");
        }
        @Override
        public void onConnectionResult(@NonNull String endpointId, @NonNull ConnectionResolution result) {
            if (result.getStatus().isSuccess()) {
                opponentEndpointId = endpointId;
                Nearby.getConnectionsClient(MainActivity.this).stopAdvertising();
                Nearby.getConnectionsClient(MainActivity.this).stopDiscovery();
                sendToWeb("window.onNearbyConnected()");
            } else {
                sendToWeb("window.onNearbyStatus('Error al conectar. Reintenta.')");
            }
        }
        @Override
        public void onDisconnected(@NonNull String endpointId) {
            opponentEndpointId = null;
            sendToWeb("window.onNearbyDisconnected()");
        }
    };

    public class NearbyJSInterface {
        @JavascriptInterface
        public void hostGame(String roomCode) {
            runOnUiThread(() -> {
                Nearby.getConnectionsClient(MainActivity.this).stopAllEndpoints();
                AdvertisingOptions options = new AdvertisingOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build();
                Nearby.getConnectionsClient(MainActivity.this)
                    .startAdvertising("Sala-" + roomCode, SERVICE_ID, connectionLifecycleCallback, options)
                    .addOnSuccessListener(v -> sendToWeb("window.onNearbyStatus('Sala " + roomCode + " creada. Esperando rival...')"))
                    .addOnFailureListener(e -> sendToWeb("window.onNearbyStatus('Error Crear: " + e.getMessage() + "')"));
            });
        }

        @JavascriptInterface
        public void joinGame(String roomCode) {
            runOnUiThread(() -> {
                Nearby.getConnectionsClient(MainActivity.this).stopAllEndpoints();
                DiscoveryOptions options = new DiscoveryOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build();
                Nearby.getConnectionsClient(MainActivity.this)
                    .startDiscovery(SERVICE_ID, new EndpointDiscoveryCallback() {
                        @Override
                        public void onEndpointFound(@NonNull String endpointId, @NonNull DiscoveredEndpointInfo info) {
                            if (info.getEndpointName().equals("Sala-" + roomCode)) {
                                sendToWeb("window.onNearbyStatus('Sala encontrada, uniendo...')");
                                Nearby.getConnectionsClient(MainActivity.this)
                                    .requestConnection("Jugador2", endpointId, connectionLifecycleCallback);
                            }
                        }
                        @Override
                        public void onEndpointLost(@NonNull String endpointId) {}
                    }, options)
                    .addOnSuccessListener(v -> sendToWeb("window.onNearbyStatus('Buscando sala " + roomCode + " cercana...')"))
                    .addOnFailureListener(e -> sendToWeb("window.onNearbyStatus('Error Buscar: " + e.getMessage() + "')"));
            });
        }

        @JavascriptInterface
        public void sendJson(String jsonStr) {
            if (opponentEndpointId != null) {
                Payload payload = Payload.fromBytes(jsonStr.getBytes(StandardCharsets.UTF_8));
                Nearby.getConnectionsClient(MainActivity.this).sendPayload(opponentEndpointId, payload);
            }
        }
    }
}
