package com.animecast.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    private static final int BG = Color.rgb(18, 20, 27);
    private static final int PANEL = Color.rgb(31, 35, 46);
    private static final int PURPLE = Color.rgb(119, 91, 220);
    private static final int WHITE = Color.WHITE;
    private static final int MUTED = Color.rgb(174, 180, 197);
    private static final String BASE = "https://animeav1.com";

    private LinearLayout root;
    private WebView web;
    private ProgressBar progress;
    private TextView loadingText;
    private TextView autoNextChip;
    private View fullscreenView;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private int savedSystemUi;
    private int savedOrientation;
    private boolean autoNext = true;
    private String rokuIp = "";
    private String currentAnimeSlug = "";
    private int currentEpisodeNumber = -1;
    private volatile String capturedMediaUrl = "";
    private volatile String capturedMediaFormat = "";
    private volatile String capturedMediaReferer = "";
    private volatile String capturedMediaCookie = "";
    private volatile String capturedMediaUserAgent = "";

    private final String[][] sections = {
        {"Inicio", BASE + "/"},
        {"Catálogo", BASE + "/catalogo"},
        {"Horario", BASE + "/horario"}
    };

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(BG);
            SharedPreferences prefs = getSharedPreferences("animecast", MODE_PRIVATE);
            autoNext = prefs.getBoolean("auto_next", true);
            rokuIp = prefs.getString("roku_ip", "");
            buildScreen();
            openSection(1);
        } catch (Throwable error) {
            showStartupError(error);
        }
    }

    private void showStartupError(Throwable error) {
        try {
            StringBuilder details = new StringBuilder();
            details.append(error.getClass().getName()).append("\\n");
            if (error.getMessage() != null) details.append(error.getMessage()).append("\\n\\n");
            for (StackTraceElement frame : error.getStackTrace()) {
                details.append(frame.toString()).append("\\n");
                if (details.length() > 7000) break;
            }
            TextView report = new TextView(this);
            report.setText("AnimeCast no pudo iniciar. Copia este error o envía una captura:\\n\\n" + details);
            report.setTextColor(Color.WHITE);
            report.setTextSize(13);
            report.setPadding(24, 24, 24, 24);
            report.setTextIsSelectable(true);
            report.setBackgroundColor(BG);
            setContentView(report);
        } catch (Throwable ignored) {
            android.widget.Toast.makeText(this, "AnimeCast falló al iniciar.", android.widget.Toast.LENGTH_LONG).show();
        }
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

    private TextView chip(String text) {
        TextView t = label(text, 13, WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(14, 10, 14, 10);
        t.setBackground(rounded(PANEL, 22));
        return t;
    }

    private void buildScreen() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(12, 8, 12, 8);

        TextView title = label("AnimeCast", 27, WHITE, true);
        root.addView(title);
        TextView subtitle = label("AnimeAV1 · Catálogo, episodios y reproducción", 12, MUTED, false);
        root.addView(subtitle);
        TextView browserButton = chip("Navegador Roku");
        root.addView(browserButton, new LinearLayout.LayoutParams(-1, 44));
        browserButton.setOnClickListener(v -> startActivity(new Intent(this, BrowserActivity.class)));

        HorizontalScrollView navScroll = new HorizontalScrollView(this);
        navScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < sections.length; i++) {
            final int index = i;
            TextView item = chip(sections[i][0]);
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
        root.addView(progress, new LinearLayout.LayoutParams(-1, 3));

        loadingText = label("Cargando AnimeAV1…", 11, MUTED, false);
        root.addView(loadingText, new LinearLayout.LayoutParams(-1, 18));

        web = new WebView(this);
        web.setBackgroundColor(BG);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void onMediaFound(String address, String mime, String page) {
                captureMedia(address, mime, page, null);
            }
        }, "AnimeCastBridge");
        // Usa la capa predeterminada de Android; evita forzar una capa HW en WebView al iniciar.
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int value) {
                progress.setProgress(value);
                progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
                loadingText.setText(value >= 100 ? "" : "Cargando AnimeAV1… " + value + "%");
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                showFullscreen(view, callback);
            }

            @Override
            public void onHideCustomView() {
                hideFullscreen();
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture, android.os.Message resultMsg) {
                // Bloqueador independiente: nunca crea ventanas emergentes para anuncios.
                return PopupAdBlocker.blockNewWindow();
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String target = request.getUrl().toString();
                captureMedia(target, "", view.getUrl(), request.getRequestHeaders());
                if (PopupAdBlocker.shouldBlock(target) || isAdRequest(target)) {
                    return emptyResponse();
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String target = request.getUrl().toString();
                if (PopupAdBlocker.shouldBlock(target) || isAdRequest(target)) return true;
                // Mantiene la navegación principal dentro de AnimeAV1. Los reproductores
                // externos incrustados siguen cargando en sus iframes.
                if (request.isForMainFrame() && !isAnimeAv1Page(target)) return true;
                return false;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (PopupAdBlocker.shouldBlock(url) || isAdRequest(url)) return true;
                if (!isAnimeAv1Page(url)) return true;
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                detectCurrentEpisode(url);
                installAdCleanupScript();
                installMediaCaptureScript();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    loadingText.setText("No se pudo cargar AnimeAV1. Comprueba la conexión.");
                }
            }
        });

        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, 8, 0, 2);

        TextView roku = chip("IP Roku");
        TextView cast = chip("CAST");
        autoNextChip = chip("");
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, 46, 1);
        p1.rightMargin = 4;
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, 46, 1);
        p2.leftMargin = 4; p2.rightMargin = 4;
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, 46, 1);
        p3.leftMargin = 4;
        footer.addView(roku, p1);
        footer.addView(cast, p2);
        footer.addView(autoNextChip, p3);
        roku.setOnClickListener(v -> showRokuDialog());
        cast.setOnClickListener(v -> castCurrentEpisode());
        autoNextChip.setOnClickListener(v -> toggleAutoNext());
        root.addView(footer);

        updateAutoNextChip();
        setContentView(root);
    }

    private boolean isAnimeAv1Page(String address) {
        try {
            String host = Uri.parse(address).getHost();
            return host != null && (host.equalsIgnoreCase("animeav1.com")
                || host.toLowerCase(Locale.ROOT).endsWith(".animeav1.com"));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isAdRequest(String address) {
        String u = address == null ? "" : address.toLowerCase(Locale.ROOT);
        String host = "";
        try { host = Uri.parse(u).getHost(); } catch (Exception ignored) {}
        if (host != null) {
            String[] blockedHosts = {
                "doubleclick.net", "googlesyndication.com", "googleadservices.com",
                "adservice.google.com", "popads.net", "popcash.net", "propellerads.com",
                "adsterra.com", "exoclick.com", "trafficjunky.net", "taboola.com",
                "outbrain.com", "adnow.com", "juicyads.com", "monetag.com",
                "hilltopads.net", "clickadu.com", "onclickads.net", "ad-maven.com",
                "trafficstars.com", "bidvertiser.com", "revcontent.com", "mgid.com",
                "pushhouse.com", "pushwelcome.com", "admaven.com", "adf.ly",
                "zeroredirect.com", " redirect.zone"
            };
            for (String domain : blockedHosts) {
                domain = domain.trim();
                if (!domain.isEmpty() && (host.equals(domain) || host.endsWith("." + domain))) return true;
            }
        }
        return u.contains("/popunder/") || u.contains("/pop-up-ad/") ||
               u.contains("/ads-banner/") || u.contains("/adserver/") ||
               u.contains("/advertisement/") || u.contains("/banner-ad/");
    }

    private WebResourceResponse emptyResponse() {
        return new WebResourceResponse(
            "text/plain", "UTF-8", 204, "No Content",
            new HashMap<String, String>(),
            new ByteArrayInputStream(new byte[0])
        );
    }

    private void installAdCleanupScript() {
        String js = "(function(){"
            + "if(window.__animeCastAdCleanup)return;window.__animeCastAdCleanup=true;"
            + "try{window.open=function(){return null;};}catch(e){}"
            + "try{if(window.Notification&&Notification.requestPermission){Notification.requestPermission=function(){return Promise.resolve('denied');};}}catch(e){}"
            + "var selectors=['iframe[src*=doubleclick]','iframe[src*=popads]','iframe[src*=popcash]',"
            + "'.adsbygoogle','.ad-container','.popup-ad','.popunder','.ad-banner','.ads-banner',"
            + "'[id^=ad_]','[id^=ads-]','[class^=advert-]','[class*=popunder]',"
            + "[class*=advert],[id*=advert],[class*=sponsor],[id*=sponsor],"
            + "a[href*=popads],a[href*=popcash],a[href*=adsterra],a[href*=doubleclick]'];"
            + "function clean(){selectors.forEach(function(s){try{document.querySelectorAll(s).forEach(function(e){e.remove();});}catch(x){}});"
            + "document.querySelectorAll('a[target=_blank]').forEach(function(a){a.removeAttribute('target');});"
            + "}"
            + "document.addEventListener('click',function(ev){var a=ev.target&&ev.target.closest?ev.target.closest('a'):null;"
            + "if(a){var h=a.href||'';try{var u=new URL(h,location.href);if(u.hostname!==location.hostname&&!/(animeav1\\.com)$/i.test(u.hostname)){ev.preventDefault();ev.stopImmediatePropagation();return false;}}catch(e){}}"
            + "},true);"
            + "clean();new MutationObserver(clean).observe(document.documentElement,{childList:true,subtree:true});"
            + "})();";
        web.evaluateJavascript(js, null);
        PopupAdBlocker.install(web);
    }


    private void installMediaCaptureScript() {
        String js = "(function(){"
            + "if(window.__animeCastMediaScan)return;window.__animeCastMediaScan=true;"
            + "function send(u,t){try{if(u&&/^https?:/i.test(u)&&/\\.(m3u8|mp4)(?:[?#]|$)/i.test(u)){window.AnimeCastBridge.onMediaFound(u,t||'',location.href);}}catch(e){}}"
            + "function scan(){try{document.querySelectorAll('video').forEach(function(v){send(v.currentSrc||v.src,'video');});"
            + "performance.getEntriesByType('resource').forEach(function(e){send(e.name,e.initiatorType||'');});}catch(e){}}"
            + "document.addEventListener('loadedmetadata',scan,true);document.addEventListener('playing',scan,true);"
            + "new MutationObserver(scan).observe(document.documentElement,{childList:true,subtree:true,attributes:true});"
            + "scan();setInterval(scan,1200);"
            + "})();";
        web.evaluateJavascript(js, null);
    }

    private void captureMedia(String address, String mime, String page, Map<String, String> requestHeaders) {
        if (address == null || address.trim().isEmpty()) return;
        String lower = address.toLowerCase(Locale.ROOT);
        String type = mime == null ? "" : mime.toLowerCase(Locale.ROOT);
        String format = (lower.matches(".*\\.m3u8(?:[?#].*)?$") || type.contains("mpegurl")) ? "hls"
            : ((lower.matches(".*\\.mp4(?:[?#].*)?$") || type.contains("video/mp4")) ? "mp4" : "");
        if (format.isEmpty()) return;
        Uri uri = Uri.parse(address);
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) return;
        String referer = page == null ? "" : page;
        if (requestHeaders != null) {
            for (Map.Entry<String, String> entry : requestHeaders.entrySet()) {
                if ("referer".equalsIgnoreCase(entry.getKey()) && entry.getValue() != null) referer = entry.getValue();
            }
        }
        final String foundFormat = format;
        final String foundReferer = referer;
        runOnUiThread(() -> {
            capturedMediaUrl = address;
            capturedMediaFormat = foundFormat;
            capturedMediaReferer = foundReferer;
            capturedMediaCookie = CookieManager.getInstance().getCookie(address);
            capturedMediaUserAgent = web == null ? "" : web.getSettings().getUserAgentString();
            if (loadingText != null) loadingText.setText("Flujo " + foundFormat.toUpperCase(Locale.ROOT) + " detectado · listo para CAST");
        });
    }

    private void detectCurrentEpisode(String pageUrl) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("/media/([a-zA-Z0-9-]+)/([0-9]+)/?")
                .matcher(Uri.parse(pageUrl).getPath() == null ? "" : Uri.parse(pageUrl).getPath());
            if (m.find()) {
                currentAnimeSlug = m.group(1);
                currentEpisodeNumber = Integer.parseInt(m.group(2));
                loadingText.setText("Episodio detectado: " + currentAnimeSlug + " · " + currentEpisodeNumber);
            } else {
                currentAnimeSlug = "";
                currentEpisodeNumber = -1;
            }
        } catch (Exception ignored) {
            currentAnimeSlug = "";
            currentEpisodeNumber = -1;
        }
    }

    private void castCurrentEpisode() {
        if (rokuIp == null || rokuIp.trim().isEmpty()) {
            Toast.makeText(this, "Primero guarda la IP del Roku", Toast.LENGTH_LONG).show();
            showRokuDialog();
            return;
        }
        if (currentAnimeSlug.isEmpty() || currentEpisodeNumber < 1) {
            Toast.makeText(this, "Abre primero la página de un episodio de AnimeAV1", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, PlaybackQueueService.class);
        intent.setAction(PlaybackQueueService.ACTION_START);
        intent.putExtra(PlaybackQueueService.EXTRA_IP, rokuIp);
        intent.putExtra(PlaybackQueueService.EXTRA_SLUG, currentAnimeSlug);
        intent.putExtra(PlaybackQueueService.EXTRA_EPISODE, currentEpisodeNumber);
        intent.putExtra(PlaybackQueueService.EXTRA_AUTO_NEXT, autoNext);
        intent.putExtra(PlaybackQueueService.EXTRA_TITLE, currentAnimeSlug.replace('-', ' '));
        intent.putExtra(PlaybackQueueService.EXTRA_MEDIA_URL, capturedMediaUrl);
        intent.putExtra(PlaybackQueueService.EXTRA_MEDIA_FORMAT, capturedMediaFormat);
        intent.putExtra(PlaybackQueueService.EXTRA_MEDIA_REFERER, capturedMediaReferer);
        intent.putExtra(PlaybackQueueService.EXTRA_MEDIA_COOKIE, capturedMediaCookie);
        intent.putExtra(PlaybackQueueService.EXTRA_MEDIA_USER_AGENT, capturedMediaUserAgent);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
        else startService(intent);
        Toast.makeText(this, "Enviando episodio a AnimeCast Receiver…", Toast.LENGTH_LONG).show();
    }

    private void toggleAutoNext() {
        autoNext = !autoNext;
        getSharedPreferences("animecast", MODE_PRIVATE).edit().putBoolean("auto_next", autoNext).apply();
        updateAutoNextChip();
        if (web != null) {
            web.evaluateJavascript("window.__animeCastAutoNextOn=" + (autoNext ? "true" : "false") + ";", null);
        }
    }

    private void updateAutoNextChip() {
        if (autoNextChip != null) {
            autoNextChip.setText("Auto-siguiente: " + (autoNext ? "Sí" : "No"));
        }
    }

    private void openSection(int index) {
        if (index < 0 || index >= sections.length || web == null) return;
        loadingText.setText("Abriendo " + sections[index][0] + "…");
        web.loadUrl(sections[index][1]);
    }

    private void showRokuDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(rokuIp);
        input.setHint("IP del Roku, por ejemplo 192.168.1.50");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setPadding(18, 12, 18, 12);
        input.setBackground(rounded(PANEL, 14));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(18, 8, 18, 4);
        box.addView(input, new LinearLayout.LayoutParams(-1, 52));
        new AlertDialog.Builder(this)
            .setTitle("Conectar con Roku")
            .setMessage("Escribe la IP local del Roku. El teléfono y el Roku deben estar en la misma red y AnimeCast Receiver debe estar instalado en el Roku.")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Probar", (d, w) -> testRoku(input.getText().toString().trim()))
            .setPositiveButton("Guardar", (d, w) -> {
                rokuIp = input.getText().toString().trim();
                getSharedPreferences("animecast", MODE_PRIVATE).edit().putString("roku_ip", rokuIp).apply();
                Toast.makeText(this, "IP del Roku guardada", Toast.LENGTH_SHORT).show();
            })
            .show();
    }

    private void testRoku(String ip) {
        if (ip.isEmpty()) {
            Toast.makeText(this, "Introduce la IP del Roku", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL("http://" + ip + ":8060/query/device-info").openConnection();
                connection.setConnectTimeout(4000);
                connection.setReadTimeout(4000);
                int code = connection.getResponseCode();
                runOnUiThread(() -> Toast.makeText(this,
                    code == 200 ? "Roku detectado en la red" : "Respuesta del Roku: " + code,
                    Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                    "No se pudo contactar el Roku. Revisa la IP y la red local.",
                    Toast.LENGTH_LONG).show());
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    private void showFullscreen(View view, WebChromeClient.CustomViewCallback callback) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden();
            return;
        }
        fullscreenView = view;
        fullscreenCallback = callback;
        savedSystemUi = getWindow().getDecorView().getSystemUiVisibility();
        savedOrientation = getRequestedOrientation();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN |
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        FrameLayout decor = (FrameLayout) getWindow().getDecorView();
        decor.addView(view, new FrameLayout.LayoutParams(-1, -1));
    }

    private void hideFullscreen() {
        if (fullscreenView == null) return;
        FrameLayout decor = (FrameLayout) getWindow().getDecorView();
        decor.removeView(fullscreenView);
        fullscreenView = null;
        getWindow().getDecorView().setSystemUiVisibility(savedSystemUi);
        setRequestedOrientation(savedOrientation);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (fullscreenCallback != null) fullscreenCallback.onCustomViewHidden();
        fullscreenCallback = null;
    }

    @Override
    public void onBackPressed() {
        if (fullscreenView != null) {
            hideFullscreen();
        } else if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            openSection(1);
        }
    }

    @Override
    protected void onDestroy() {
        if (fullscreenView != null) hideFullscreen();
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
