package com.animecast.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;

public class MainActivity extends Activity {
    private final int BG = Color.rgb(18, 20, 27);
    private final int PANEL = Color.rgb(31, 35, 46);
    private final int PURPLE = Color.rgb(119, 91, 220);
    private final int WHITE = Color.WHITE;
    private final int MUTED = Color.rgb(174, 180, 197);

    private LinearLayout root;
    private WebView web;
    private TextView loadingText;
    private ProgressBar progress;
    private String rokuIp = "";
    private String lastUrl = "";

    private static final String BASE = "https://anime-latino.com";
    private final String[][] sections = {
        {"Inicio", BASE + "/"},
        {"Anime", BASE + "/animes/"},
        {"Series", BASE + "/series/"},
        {"Películas", BASE + "/peliculas/"},
        {"Capítulos", BASE + "/capitulos/"},
        {"En emisión", BASE + "/animes/?estado=emision"}
    };

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(BG);
        SharedPreferences prefs = getSharedPreferences("animecast", MODE_PRIVATE);
        rokuIp = prefs.getString("roku_ip", "");
        buildScreen();
        openSection(1);
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private void buildScreen() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(12, 8, 12, 8);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        TextView title = label("AnimeCast", 27, WHITE, true);
        header.addView(title);
        TextView subtitle = label("Catálogo completo · Anime, series, películas y capítulos", 12, MUTED, false);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = 2;
        header.addView(subtitle, subtitleParams);
        root.addView(header);

        HorizontalScrollView navScroll = new HorizontalScrollView(this);
        navScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < sections.length; i++) {
            final int index = i;
            TextView item = label(sections[i][0], 13, WHITE, true);
            item.setGravity(17);
            item.setPadding(15, 10, 15, 10);
            item.setBackground(rounded(PANEL, 24));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.rightMargin = 7;
            p.topMargin = 10;
            p.bottomMargin = 9;
            nav.addView(item, p);
            item.setOnClickListener(v -> openSection(index));
        }
        navScroll.addView(nav);
        root.addView(navScroll, new LinearLayout.LayoutParams(-1, -2));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(PURPLE));
        progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(PURPLE));
        root.addView(progress, new LinearLayout.LayoutParams(-1, 3));

        loadingText = label("Conectando al catálogo…", 11, MUTED, false);
        root.addView(loadingText, new LinearLayout.LayoutParams(-1, 18));

        web = new WebView(this);
        web.setBackgroundColor(BG);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int value) {
                progress.setProgress(value);
                progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
                loadingText.setText(value >= 100 ? "" : "Cargando catálogo… " + value + "%");
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleNavigation(request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    loadingText.setText("No se pudo cargar la página. Comprueba tu conexión.");
                }
            }
        });

        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, 8, 0, 2);
        TextView roku = actionChip("Conectar Roku");
        TextView send = actionChip("Enviar enlace");
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, 46, 1);
        left.rightMargin = 6;
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, 46, 1);
        right.leftMargin = 6;
        footer.addView(roku, left);
        footer.addView(send, right);
        roku.setOnClickListener(v -> showRokuDialog());
        send.setOnClickListener(v -> showSendDialog(""));
        root.addView(footer);

        setContentView(root);
    }

    private TextView actionChip(String text) {
        TextView t = label(text, 14, WHITE, true);
        t.setGravity(17);
        t.setBackground(rounded(PURPLE, 14));
        return t;
    }

    private void openSection(int index) {
        if (index < 0 || index >= sections.length || web == null) return;
        loadingText.setText("Abriendo " + sections[index][0] + "…");
        web.loadUrl(sections[index][1]);
    }

    private boolean handleNavigation(String address) {
        String lower = address.toLowerCase(Locale.ROOT);
        String clean = lower.split("\\?")[0].split("#")[0];
        if (clean.endsWith(".m3u8") || clean.endsWith(".mp4")) {
            showSendDialog(address);
            return true;
        }
        return false;
    }

    private void showRokuDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(rokuIp);
        input.setHint("192.168.1.50");
        input.setInputType( android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI );
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setPadding(18, 12, 18, 12);
        input.setBackground(rounded(PANEL, 14));

        LinearLayout box = new LinearLayout(this);
        box.setPadding(18, 8, 18, 4);
        box.addView(input, new LinearLayout.LayoutParams(-1, 52));

        new AlertDialog.Builder(this)
            .setTitle("Conectar con Roku")
            .setMessage("Escribe la IP que aparece en Ajustes > Red > Acerca de.")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Probar", (dialog, which) -> testRoku(input.getText().toString().trim()))
            .setPositiveButton("Guardar", (dialog, which) -> {
                rokuIp = input.getText().toString().trim();
                getSharedPreferences("animecast", MODE_PRIVATE).edit().putString("roku_ip", rokuIp).apply();
                toast(rokuIp.isEmpty() ? "IP borrada" : "IP del Roku guardada");
            })
            .show();
    }

    private void testRoku(String ip) {
        if (ip.isEmpty()) {
            toast("Introduce la IP del Roku");
            return;
        }
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                URL endpoint = new URL("http://" + ip + ":8060/query/device-info");
                connection = (HttpURLConnection) endpoint.openConnection();
                connection.setConnectTimeout(4500);
                connection.setReadTimeout(4500);
                int code = connection.getResponseCode();
                runOnUiThread(() -> toast(code == 200 ? "Roku encontrado" : "Respuesta del Roku: " + code));
            } catch (Exception e) {
                runOnUiThread(() -> toast("No se pudo conectar. Revisa la IP y que ambos estén en la misma red."));
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    private void showSendDialog(String suggestedUrl) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(suggestedUrl);
        input.setHint("https://servidor/video.m3u8");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setPadding(18, 12, 18, 12);
        input.setBackground(rounded(PANEL, 14));

        LinearLayout box = new LinearLayout(this);
        box.setPadding(18, 8, 18, 4);
        box.addView(input, new LinearLayout.LayoutParams(-1, 52));

        new AlertDialog.Builder(this)
            .setTitle("Enviar video al Roku")
            .setMessage("Pega una URL directa MP4 o HLS (.m3u8). La dirección debe poder abrirse desde el televisor.")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Enviar", (dialog, which) -> {
                lastUrl = input.getText().toString().trim();
                sendUrlToRoku(lastUrl);
            })
            .show();
    }

    private void sendUrlToRoku(String address) {
        if (address.isEmpty() || !(address.startsWith("https://") || address.startsWith("http://"))) {
            toast("Introduce una URL válida que comience con http:// o https://");
            return;
        }
        if (rokuIp.isEmpty()) {
            toast("Primero configura la IP del Roku");
            showRokuDialog();
            return;
        }
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                URL endpoint = new URL("http://" + rokuIp + ":8060/input");
                connection = (HttpURLConnection) endpoint.openConnection();
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(6000);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                String type = address.toLowerCase(Locale.ROOT).contains(".m3u8") ? "hls" : "video";
                String body = "url=" + URLEncoder.encode(address, "UTF-8") + "&mediaType=" + type;
                try (java.io.OutputStream stream = connection.getOutputStream()) {
                    stream.write(body.getBytes("UTF-8"));
                    stream.flush();
                }
                int code = connection.getResponseCode();
                runOnUiThread(() -> toast(code >= 200 && code < 300 ? "Solicitud enviada al Roku" : "Roku respondió: " + code));
            } catch (Exception e) {
                runOnUiThread(() -> toast("No se pudo enviar. Comprueba la IP y la conexión local."));
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    private void toast(String value) {
        Toast.makeText(this, value, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            openSection(1);
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.setWebChromeClient(null);
            web.setWebViewClient(null);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
