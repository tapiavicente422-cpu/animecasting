package com.animecast.app;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.wifi.WifiManager;
import android.text.format.Formatter;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.InetAddress;
import java.net.URL;
import java.net.HttpURLConnection;
import java.net.URLEncoder;

public class BrowserActivity extends Activity {
    private WebView web;
    private EditText address;
    private TextView status;
    private volatile byte[] latestFrame = new byte[0];
    private volatile boolean running = true;
    private ServerSocket server;
    private String rokuIp = "";
    private android.os.Handler handler = new android.os.Handler();
    private final Runnable frameTask = new Runnable() {
        @Override public void run() {
            if (!running || web == null) return;
            try {
                captureFrame();
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Error al capturar pantalla: " + e.getClass().getSimpleName()));
            }
            handler.postDelayed(this, 650);
        }
    };

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        rokuIp = getSharedPreferences("animecast", MODE_PRIVATE).getString("roku_ip", "");
        buildUi();
        startServer();
        handler.post(frameTask);
        web.loadUrl("https://www.google.com");
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(10, 10, 10, 10);
        root.setBackgroundColor(0xff151821);
        LinearLayout bar = new LinearLayout(this);
        address = new EditText(this);
        address.setSingleLine(true);
        address.setText("https://www.google.com");
        address.setTextColor(0xffffffff);
        address.setHint("Dirección web");
        bar.addView(address, new LinearLayout.LayoutParams(0, 48, 1));
        Button go = new Button(this);
        go.setText("IR");
        bar.addView(go, new LinearLayout.LayoutParams(-2, 48));
        root.addView(bar);
        go.setOnClickListener(v -> navigate(address.getText().toString()));
        address.setOnEditorActionListener((v, action, event) -> { navigate(address.getText().toString()); return true; });
        status = new TextView(this);
        status.setTextColor(0xffdddddd);
        status.setTextSize(12);
        status.setPadding(4, 5, 4, 8);
        root.addView(status);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadsImagesAutomatically(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) { address.setText(url); }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        Button connect = new Button(this);
        connect.setText("CONECTAR CON ROKU");
        root.addView(connect, new LinearLayout.LayoutParams(-1, 48));
        connect.setOnClickListener(v -> launchOnRoku());
        setContentView(root);
        showNetworkInfo();
    }

    private void showNetworkInfo() {
        try {
            WifiManager wm = (WifiManager)getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            String ip = Formatter.formatIpAddress(wm.getConnectionInfo().getIpAddress());
            status.setText("Servidor: http://" + ip + ":8765 · Roku: " + (rokuIp.isEmpty() ? "sin configurar" : rokuIp));
        } catch (Exception e) { status.setText("Conecta el celular y el Roku a la misma red Wi-Fi."); }
    }

    private void navigate(String raw) {
        if (raw == null) return;
        String u = raw.trim();
        if (u.isEmpty()) return;
        if (!u.matches("(?i)^https?://.*")) {
            if (u.contains(" ") || !u.contains(".")) {
                try { u = "https://www.google.com/search?q=" + URLEncoder.encode(u, "UTF-8"); } catch (Exception ignored) {}
            } else u = "https://" + u;
        }
        web.loadUrl(u);
    }

    private void launchOnRoku() {
        if (rokuIp.isEmpty()) {
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setHint("IP del Roku, ejemplo 192.168.1.50");
            new android.app.AlertDialog.Builder(this).setTitle("IP del Roku").setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Conectar", (d, w) -> {
                    rokuIp = input.getText().toString().trim();
                    getSharedPreferences("animecast", MODE_PRIVATE).edit().putString("roku_ip", rokuIp).apply();
                    sendLaunch();
                }).show();
        } else sendLaunch();
    }

    private void sendLaunch() {
        try {
            WifiManager wm = (WifiManager)getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            String phoneIp = Formatter.formatIpAddress(wm.getConnectionInfo().getIpAddress());
            new Thread(() -> {
                HttpURLConnection c = null;
                try {
                    URL u = new URL("http://" + rokuIp + ":8060/launch/dev?browser=1&phoneIp=" + URLEncoder.encode(phoneIp, "UTF-8"));
                    c = (HttpURLConnection)u.openConnection();
                    c.setRequestMethod("POST");
                    c.setConnectTimeout(4000);
                    c.setReadTimeout(4000);
                    int code = c.getResponseCode();
                    runOnUiThread(() -> Toast.makeText(this, code >= 200 && code < 300 ? "Abriendo navegador en Roku…" : "Roku respondió: " + code, Toast.LENGTH_LONG).show());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "No se pudo contactar el Roku. Revisa IP y Wi-Fi.", Toast.LENGTH_LONG).show());
                } finally { if (c != null) c.disconnect(); }
            }).start();
        } catch (Exception e) { Toast.makeText(this, "No se pudo obtener la IP del celular.", Toast.LENGTH_LONG).show(); }
    }

    private void captureFrame() {
        if (web == null || web.getWidth() < 1 || web.getHeight() < 1) return;
        Bitmap bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(0xff101010);
        float scale = Math.min(1280f / web.getWidth(), 720f / web.getHeight());
        canvas.save();
        canvas.scale(scale, scale);
        web.draw(canvas);
        canvas.restore();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 68, out);
        latestFrame = out.toByteArray();
        bmp.recycle();
    }

    private void startServer() {
        new Thread(() -> {
            try {
                server = new ServerSocket(8765, 10, InetAddress.getByName("0.0.0.0"));
                runOnUiThread(() -> status.setText(status.getText() + " · servidor activo"));
                while (running) {
                    Socket client = server.accept();
                    new Thread(() -> handle(client)).start();
                }
            } catch (Exception error) {
                runOnUiThread(() -> status.setText("Error del servidor: " + error.getClass().getSimpleName() + " · " + error.getMessage()));
            }
        }, "RokuBrowserServer").start();
    }

    private void handle(Socket socket) {
        try {
            socket.setSoTimeout(3000);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            int ch;
            while ((ch = in.read()) != -1 && ch != '\n') line.write(ch);
            String request = line.toString("UTF-8").trim();
            String[] parts = request.split(" ");
            String path = parts.length > 1 ? parts[1] : "/";
            BufferedOutputStream out = new BufferedOutputStream(socket.getOutputStream());
            if (path.startsWith("/health")) {
                byte[] body = ("AnimeCast server OK; frameBytes=" + latestFrame.length).getBytes("UTF-8");
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                out.write(body);
            } else if (path.startsWith("/frame.jpg")) {
                byte[] data = latestFrame;
                if (data.length == 0) {
                    byte[] body = "Frame not ready".getBytes("UTF-8");
                    out.write(("HTTP/1.1 503 Service Unavailable\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                    out.write(body);
                } else {
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nCache-Control: no-store\r\nContent-Length: " + data.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                    out.write(data);
                }
            } else {
                if (path.startsWith("/control?")) {
                    int p = path.indexOf("key=");
                    if (p >= 0) {
                        String key = path.substring(p + 4).split("&")[0];
                        runOnUiThread(() -> handleKey(key));
                    }
                }
                byte[] body = "OK".getBytes("UTF-8");
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                out.write(body);
            }
            out.flush();
        } catch (Exception ignored) {
        } finally { try { socket.close(); } catch (Exception ignored) {} }
    }

    private void handleKey(String key) {
        if (web == null) return;
        switch (key) {
            case "up": web.evaluateJavascript("window.scrollBy(0,-Math.max(220,innerHeight*0.65))", null); break;
            case "down": web.evaluateJavascript("window.scrollBy(0,Math.max(220,innerHeight*0.65))", null); break;
            case "left": web.evaluateJavascript("window.scrollBy(-innerWidth*0.7,0)", null); break;
            case "right": web.evaluateJavascript("window.scrollBy(innerWidth*0.7,0)", null); break;
            case "select": web.evaluateJavascript("(function(){var e=document.elementFromPoint(innerWidth/2,innerHeight/2);if(e)e.click();})()", null); break;
            case "back": if (web.canGoBack()) web.goBack(); break;
        }
    }

    @Override protected void onDestroy() {
        running = false;
        handler.removeCallbacks(frameTask);
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        if (web != null) { web.stopLoading(); web.destroy(); web = null; }
        super.onDestroy();
    }
}