package com.arshooter.fps;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

public class MainActivity extends BridgeActivity {
    private static final int LAN_PORT = 8888;
    private ServerSocket serverSocket;
    private Socket activeSocket;
    private PrintWriter outWriter;
    private volatile boolean isRunning = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, 100);
        }

        this.bridge.getWebView().getSettings().setJavaScriptEnabled(true);
        this.bridge.getWebView().addJavascriptInterface(new LanJSInterface(), "LanBridge");
        this.bridge.getWebView().setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                request.grant(request.getResources());
            }
        });
    }

    private void sendToWeb(String jsCode) {
        runOnUiThread(() -> this.bridge.getWebView().evaluateJavascript(jsCode, null));
    }

    private void closeConnections() {
        isRunning = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (Exception ignored) {}
        try { if (activeSocket != null) activeSocket.close(); } catch (Exception ignored) {}
    }

    private String getLocalIpAddress() {
        try {
            for (NetworkInterface intf : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InetAddress addr : Collections.list(intf.getInetAddresses())) {
                    if (!addr.isLoopbackAddress() && addr instanceof Inet4Address) {
                        String ip = addr.getHostAddress();
                        if (ip != null && ip.startsWith("192.168.")) return ip;
                    }
                }
            }
        } catch (Exception ignored) {}
        return "192.168.43.1";
    }

    private void startListening(Socket socket) {
        activeSocket = socket;
        isRunning = true;
        new Thread(() -> {
            try {
                outWriter = new PrintWriter(socket.getOutputStream(), true);
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                sendToWeb("window.onLanConnected()");
                String line;
                while (isRunning && (line = reader.readLine()) != null) {
                    if (!line.trim().isEmpty()) {
                        String b64 = Base64.encodeToString(line.trim().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                        sendToWeb("window.onLanMessageB64('" + b64 + "')");
                    }
                }
            } catch (Exception e) {
                if (isRunning) sendToWeb("window.onLanDisconnected()");
            }
        }).start();
    }

    public class LanJSInterface {
        @JavascriptInterface
        public String getMyIp() {
            return getLocalIpAddress();
        }

        @JavascriptInterface
        public void hostGame() {
            closeConnections();
            new Thread(() -> {
                try {
                    String myIp = getLocalIpAddress();
                    serverSocket = new ServerSocket(LAN_PORT);
                    sendToWeb("window.onLanStatus('Sala creada. Dile a tu rival tu IP: " + myIp + "')");
                    Socket client = serverSocket.accept();
                    serverSocket.close();
                    startListening(client);
                } catch (Exception e) {
                    sendToWeb("window.onLanStatus('Error al crear sala: " + e.getMessage() + "')");
                }
            }).start();
        }

        @JavascriptInterface
        public void joinGame(String hostIp) {
            closeConnections();
            new Thread(() -> {
                try {
                    sendToWeb("window.onLanStatus('Conectando a " + hostIp + "...')");
                    Socket socket = new Socket(hostIp.trim(), LAN_PORT);
                    startListening(socket);
                } catch (Exception e) {
                    sendToWeb("window.onLanStatus('No se pudo conectar a " + hostIp + ". Revisa el Wi-Fi.')");
                }
            }).start();
        }

        @JavascriptInterface
        public void sendJson(String jsonStr) {
            new Thread(() -> {
                try {
                    if (outWriter != null) {
                        outWriter.println(jsonStr);
                        outWriter.flush();
                    }
                } catch (Exception ignored) {}
            }).start();
        }
    }
}
