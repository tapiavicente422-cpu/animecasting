package com.animecast.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PlaybackQueueService extends Service {
    public static final String ACTION_START = "com.animecast.app.START_CAST_QUEUE";
    public static final String ACTION_STOP = "com.animecast.app.STOP_CAST_QUEUE";
    public static final String EXTRA_IP = "roku_ip";
    public static final String EXTRA_SLUG = "anime_slug";
    public static final String EXTRA_EPISODE = "episode_number";
    public static final String EXTRA_AUTO_NEXT = "auto_next";
    public static final String EXTRA_TITLE = "anime_title";
    public static final String EXTRA_MEDIA_URL = "media_url";
    public static final String EXTRA_MEDIA_FORMAT = "media_format";
    public static final String EXTRA_MEDIA_REFERER = "media_referer";
    public static final String EXTRA_MEDIA_COOKIE = "media_cookie";
    public static final String EXTRA_MEDIA_USER_AGENT = "media_user_agent";

    private static final String TAG = "AnimeCastQueue";
    private static final String BASE = "https://animeav1.com";
    private static final int NOTIFICATION_ID = 4317;
    private static final String CHANNEL_ID = "animecast_playback";
    private final AtomicBoolean running = new AtomicBoolean(false);

    private String rokuIp = "";
    private String animeSlug = "";
    private String animeTitle = "";
    private String capturedMediaUrl = "";
    private String capturedMediaFormat = "";
    private String capturedMediaReferer = "";
    private String capturedMediaCookie = "";
    private String capturedMediaUserAgent = "";
    private int currentEpisode = 1;
    private int queuedEpisode = -1;
    private boolean autoNext = true;
    private Thread worker;
    private PowerManager.WakeLock wakeLock;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopQueue("Reproducción detenida");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent == null || !ACTION_START.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        rokuIp = safe(intent.getStringExtra(EXTRA_IP));
        animeSlug = safe(intent.getStringExtra(EXTRA_SLUG));
        currentEpisode = intent.getIntExtra(EXTRA_EPISODE, 1);
        autoNext = intent.getBooleanExtra(EXTRA_AUTO_NEXT, true);
        animeTitle = safe(intent.getStringExtra(EXTRA_TITLE));
        capturedMediaUrl = safe(intent.getStringExtra(EXTRA_MEDIA_URL));
        capturedMediaFormat = safe(intent.getStringExtra(EXTRA_MEDIA_FORMAT));
        capturedMediaReferer = safe(intent.getStringExtra(EXTRA_MEDIA_REFERER));
        capturedMediaCookie = safe(intent.getStringExtra(EXTRA_MEDIA_COOKIE));
        capturedMediaUserAgent = safe(intent.getStringExtra(EXTRA_MEDIA_USER_AGENT));

        if (rokuIp.isEmpty() || animeSlug.isEmpty() || currentEpisode < 1) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (worker != null && worker.isAlive()) {
            running.set(false);
            worker.interrupt();
        }

        startForeground(NOTIFICATION_ID, buildNotification("Conectando con AnimeCast Receiver…"));
        acquireWakeLock();

        running.set(true);
        worker = new Thread(this::runQueue, "AnimeCast-Roku-Queue");
        worker.start();
        return START_NOT_STICKY;
    }

    private void runQueue() {
        try {
            ResolvedMedia first = capturedMediaUrl.isEmpty()
                ? resolveEpisode(currentEpisode)
                : new ResolvedMedia(capturedMediaUrl, capturedMediaFormat.isEmpty() ? "hls" : capturedMediaFormat,
                    animeTitle + " · Episodio " + currentEpisode, capturedMediaReferer, capturedMediaCookie, capturedMediaUserAgent);
            if (first == null) {
                updateNotification("No hay una fuente directa accesible para el episodio " + currentEpisode + ". El Roku no puede abrir páginas de reproductor ni enlaces que exijan cabeceras.");
                sleep(8000);
                return;
            }

            if (!sendMedia("launch", first, false)) {
                updateNotification("Roku no aceptó el envío. Instala y abre AnimeCast Receiver en el Roku.");
                sleep(8000);
                return;
            }

            updateNotification("Reproduciendo en Roku · Episodio " + currentEpisode);
            if (!autoNext) {
                updateNotification("Enviado al Roku. Auto-siguiente desactivado.");
                sleep(5000);
                return;
            }

            long lastPosition = -1;
            long lastSeenPlaying = System.currentTimeMillis();
            boolean startupWarningShown = false;
            int stalledCycles = 0;

            while (running.get()) {
                PlayerState state = queryPlayer();
                if (state == null) {
                    stalledCycles++;
                    if (stalledCycles > 90) {
                        updateNotification("No se pudo leer el estado del Roku. El video puede seguir reproduciéndose.");
                        break;
                    }
                    sleep(4000);
                    continue;
                }

                if ("play".equalsIgnoreCase(state.state)) {
                    stalledCycles = 0;
                    lastSeenPlaying = System.currentTimeMillis();

                    // Detectar que el episodio encolado empezó: el contador vuelve cerca de cero.
                    if (queuedEpisode > 0 && lastPosition > 15000 && state.positionMs >= 0
                            && state.positionMs < 12000) {
                        currentEpisode = queuedEpisode;
                        queuedEpisode = -1;
                        updateNotification("Reproduciendo episodio " + currentEpisode + " · preparando el siguiente");
                    }

                    // Media Assistant solo mantiene un elemento en cola. Lo rellenamos cerca del final,
                    // para reducir el riesgo de que los enlaces temporales caduquen.
                    boolean nearEnd = state.durationMs > 0
                            && state.positionMs >= Math.max(0, state.durationMs - 45000);
                    if (queuedEpisode < 0 && nearEnd) {
                        int candidate = currentEpisode + 1;
                        ResolvedMedia next = resolveEpisode(candidate);
                        if (next != null && sendMedia("input", next, true)) {
                            queuedEpisode = candidate;
                            updateNotification("Siguiente capítulo preparado · " + candidate);
                        } else {
                            updateNotification("No se pudo preparar el capítulo " + candidate + ". Se mantiene el actual.");
                            // No repetir la misma petición cada pocos segundos.
                            sleep(30000);
                        }
                    }

                    lastPosition = state.positionMs;
                } else {
                    // Distingue una orden recibida de una reproducción que realmente arrancó.
                    long waited = System.currentTimeMillis() - lastSeenPlaying;
                    if (!startupWarningShown && waited > 45000L) {
                        updateNotification("AnimeCast Receiver recibió el enlace, pero el video no inició. La fuente puede estar bloqueada o usar un formato no compatible.");
                        startupWarningShown = true;
                    }
                    if (waited > 10 * 60 * 1000L) {
                        updateNotification("Media Assistant no inició la reproducción después de 10 minutos.");
                        break;
                    }
                }
                sleep(3500);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error en la cola de reproducción", e);
            updateNotification("Error de reproducción: " + safe(e.getMessage()));
            sleep(7000);
        } finally {
            running.set(false);
            releaseWakeLock();
            stopForeground(true);
            stopSelf();
        }
    }

    private String detectMediaAssistantChannel() {
        String xml = request("GET", "/query/apps", null);
        if (xml != null) {
            Matcher m = Pattern.compile("(?is)<app[^>]*id=\"([^\"]+)\"[^>]*>(.*?)</app>").matcher(xml);
            while (m.find()) {
                String id = m.group(1).trim();
                String name = m.group(2).replaceAll("<[^>]+>", "").trim();
                if (name.toLowerCase(Locale.ROOT).contains("media assistant")) return id;
            }
            if (xml.toLowerCase(Locale.ROOT).contains("media assistant")
                    && xml.contains("782875")) return "782875";
        }
        return "782875";
    }

    private ResolvedMedia resolveEpisode(int episode) {
        String page = BASE + "/media/" + animeSlug + "/" + episode;
        String html = fetchText(page, BASE + "/");
        if (html == null || html.isEmpty()) return null;

        List<Source> sources = parseSources(html);
        // Priorizar archivos MP4 directos. HLS se prueba al final porque algunos
        // servidores Zilla exigen Referer/Origin, cabeceras que Media Assistant
        // no permite adjuntar al enlace enviado al Roku.
        String[] priority = {"MP4Upload", "YourUpload", "PDrain", "HLS"};
        for (String provider : priority) {
            for (Source source : sources) {
                if (!provider.equalsIgnoreCase(source.server)) continue;
                ResolvedMedia candidate = null;
                if ("PDrain".equalsIgnoreCase(provider)) {
                    candidate = resolvePixeldrain(source.url, episode);
                } else if ("HLS".equalsIgnoreCase(provider)) {
                    candidate = resolveZilla(source.url, episode);
                } else if ("MP4Upload".equalsIgnoreCase(provider)) {
                    candidate = resolveMp4Upload(source.url, episode);
                } else if ("YourUpload".equalsIgnoreCase(provider)) {
                    candidate = resolveYourUpload(source.url, episode);
                }

                // Comprueba desde el teléfono que el enlace entregue video real
                // sin depender de una página HTML, cookies o cabeceras especiales.
                if (candidate != null && isDirectMediaReachable(candidate)) return candidate;
            }
        }
        return null;
    }

    private List<Source> parseSources(String html) {
        List<Source> result = new ArrayList<>();
        // Acepta objetos JavaScript con claves sin comillas y JSON con claves citadas.
        // También tolera que "url" aparezca antes que "server".
        Pattern objectPattern = Pattern.compile("\\{[^{}]*\\}", Pattern.DOTALL);
        Pattern serverPattern = Pattern.compile("[\"']?server[\"']?\\s*:\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Pattern urlPattern = Pattern.compile("[\"']?url[\"']?\\s*:\\s*[\"']((?:\\\\.|[^\"'])*)[\"']", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Matcher objects = objectPattern.matcher(html);
        while (objects.find()) {
            String object = objects.group();
            Matcher serverMatcher = serverPattern.matcher(object);
            Matcher urlMatcher = urlPattern.matcher(object);
            if (!serverMatcher.find() || !urlMatcher.find()) continue;

            String server = serverMatcher.group(1).trim();
            String url = unescape(urlMatcher.group(1).trim());
            if (url.startsWith("http://") || url.startsWith("https://")) {
                result.add(new Source(server, url));
            }
        }
        return result;
    }

    private ResolvedMedia resolveZilla(String embedUrl, int episode) {
        Matcher m = Pattern.compile("(?i)/play/([0-9a-f]{32})").matcher(embedUrl);
        if (!m.find()) return null;
        String direct = embedUrl.replace("/play/" + m.group(1), "/m3u8/" + m.group(1));
        // Media Assistant no permite configurar Referer. Algunos servidores Zilla pueden rechazar
        // el enlace directo si exigen ese encabezado; si eso ocurre se prueba otro servidor.
        return new ResolvedMedia(direct, "hls", animeTitle + " · Episodio " + episode);
    }

    private ResolvedMedia resolvePixeldrain(String embedUrl, int episode) {
        Matcher m = Pattern.compile("(?i)pixeldrain\\.(?:com|dev)/u/([A-Za-z0-9]+)").matcher(embedUrl);
        if (!m.find()) return null;
        String direct = "https://pixeldrain.com/api/file/" + m.group(1) + "?download";
        return new ResolvedMedia(direct, "mp4", animeTitle + " · Episodio " + episode);
    }

    private ResolvedMedia resolveMp4Upload(String embedUrl, int episode) {
        if (!embedUrl.toLowerCase(Locale.ROOT).contains("mp4upload.com")) return null;
        String html = fetchText(embedUrl, BASE + "/");
        String direct = findFirst(html,
            "(?i)\\bsrc\\s*:\\s*[\"'](https?://[^\"']+\\.mp4(?:[?#][^\"']*)?)[\"']",
            "(?i)<source\\s+[^>]*\\bsrc\\s*=\\s*[\"'](https?://[^\"']+\\.mp4(?:[?#][^\"']*)?)[\"']"
        );
        if (direct == null) return null;
        return new ResolvedMedia(direct, "mp4", animeTitle + " · Episodio " + episode);
    }

    private ResolvedMedia resolveYourUpload(String embedUrl, int episode) {
        if (!embedUrl.toLowerCase(Locale.ROOT).contains("yourupload.com")) return null;
        String html = fetchText(embedUrl, BASE + "/");
        String direct = findFirst(html,
            "(?i)\\bfile\\s*:\\s*[\"'](https?://[^\"']+)[\"']",
            "(?i)<meta\\s+[^>]*property=[\"']og:video[\"'][^>]*content=[\"'](https?://[^\"']+)[\"']"
        );
        if (direct == null) return null;
        return new ResolvedMedia(direct, "mp4", animeTitle + " · Episodio " + episode);
    }

    private boolean isDirectMediaReachable(ResolvedMedia media) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(media.url).openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            connection.setRequestProperty("Range", "bytes=0-31");
            connection.setRequestProperty("Accept",
                "hls".equalsIgnoreCase(media.format)
                    ? "application/vnd.apple.mpegurl,application/x-mpegURL,*/*"
                    : "video/mp4,application/octet-stream,*/*");
            // No se envía Referer: Roku Media Assistant tampoco permite configurar
            // ese encabezado, por lo que una fuente que lo exige no servirá en la TV.
            int code = connection.getResponseCode();
            if (code != 200 && code != 206) {
                Log.w(TAG, "Fuente rechazada por el servidor: HTTP " + code + " · " + media.url);
                return false;
            }

            String type = connection.getContentType();
            type = type == null ? "" : type.toLowerCase(Locale.ROOT);
            try (InputStream in = connection.getInputStream()) {
                byte[] sample = new byte[32];
                int count = in.read(sample);
                if ("hls".equalsIgnoreCase(media.format)) {
                    String prefix = count > 0
                        ? new String(sample, 0, count, StandardCharsets.UTF_8).trim()
                        : "";
                    return type.contains("mpegurl") || prefix.startsWith("#EXTM3U");
                }

                if (type.startsWith("video/") || type.contains("octet-stream")) return true;
                // Algunas CDNs omiten el MIME correcto, pero conservan la firma ISO-BMFF.
                return count >= 8 && sample[4] == 'f' && sample[5] == 't'
                    && sample[6] == 'y' && sample[7] == 'p';
            }
        } catch (Exception e) {
            Log.w(TAG, "Fuente no accesible directamente desde Roku: " + media.url, e);
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String findFirst(String html, String... regexes) {
        if (html == null) return null;
        for (String regex : regexes) {
            Matcher m = Pattern.compile(regex).matcher(html);
            if (m.find()) return unescape(m.group(1));
        }
        return null;
    }

    private String fetchText(String address, String referer) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(12000);
            connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36");
            connection.setRequestProperty("Referer", referer);
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 400) return null;
            try (InputStream in = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) out.append(line).append('\n');
                return out.toString();
            }
        } catch (Exception e) {
            Log.w(TAG, "No se pudo consultar " + address, e);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private boolean sendMedia(String endpoint, ResolvedMedia media, boolean enqueue) {
        // AnimeCast Receiver es un canal Roku propio instalado como canal de desarrollo.
        // Cada lanzamiento recibe la URL directa y el tipo de flujo como parámetros.
        StringBuilder query = new StringBuilder();
        query.append("mediaUrl=").append(enc(media.url));
        query.append("&streamFormat=").append(enc(media.format));
        query.append("&videoName=").append(enc(media.name));
        if (!media.referer.isEmpty()) query.append("&referer=").append(enc(media.referer));
        if (!media.cookie.isEmpty()) query.append("&cookie=").append(enc(media.cookie));
        if (!media.userAgent.isEmpty()) query.append("&userAgent=").append(enc(media.userAgent));
        String route = "input".equalsIgnoreCase(endpoint) ? "/input?" : "/launch/dev?";
        String response = request("POST", route + query, "");
        return response != null;
    }

    private PlayerState queryPlayer() {
        String xml = request("GET", "/query/media-player", null);
        if (xml == null) return null;
        Matcher state = Pattern.compile("(?i)<player[^>]*state=\"([^\"]+)\"").matcher(xml);
        if (!state.find()) return null;
        long position = parseMillis(xml, "position");
        long duration = parseMillis(xml, "duration");
        return new PlayerState(state.group(1), position, duration);
    }

    private long parseMillis(String xml, String tag) {
        Matcher m = Pattern.compile("(?is)<" + tag + ">\\s*([0-9]+)\\s*ms\\s*</" + tag + ">").matcher(xml);
        if (!m.find()) return -1;
        try { return Long.parseLong(m.group(1)); } catch (Exception e) { return -1; }
    }

    private String request(String method, String path, String body) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http://" + rokuIp + ":8060" + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(6000);
            if ("POST".equals(method)) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) {
                    if (bytes.length > 0) out.write(bytes);
                }
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 400
                ? connection.getInputStream() : connection.getErrorStream();
            StringBuilder result = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) result.append(line);
                }
            }
            if (code >= 200 && code < 300) return result.toString();
            Log.w(TAG, "Roku ECP " + path + " respondió " + code);
            return null;
        } catch (Exception e) {
            Log.w(TAG, "Error Roku ECP " + path, e);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AnimeCast:PlaybackQueue");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(8 * 60 * 60 * 1000L);
            }
        } catch (Exception e) {
            Log.w(TAG, "No se pudo adquirir wake lock", e);
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
        wakeLock = null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "AnimeCast · reproducción Roku", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Mantiene preparada la cola de episodios mientras el teléfono está bloqueado.");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String text) {
        Intent stopIntent = new Intent(this, PlaybackQueueService.class);
        stopIntent.setAction(ACTION_STOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent stop = PendingIntent.getService(this, 1, stopIntent, flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("AnimeCast · Roku")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(
                android.R.drawable.ic_media_pause, "Detener", stop).build());
        return builder.build();
    }

    private void updateNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private void stopQueue(String message) {
        running.set(false);
        if (worker != null) worker.interrupt();
        updateNotification(message);
        releaseWakeLock();
        stopForeground(true);
    }

    private String enc(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (Exception e) { return value; }
    }

    private String unescape(String value) {
        if (value == null) return "";
        return value.replace("\\/", "/")
            .replace("\\u002F", "/")
            .replace("&amp;", "&")
            .replace("\\u0026", "&")
            .replace("\\u003D", "=");
    }

    private String safe(String value) { return value == null ? "" : value; }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    @Override
    public void onDestroy() {
        running.set(false);
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private static class Source {
        final String server;
        final String url;
        Source(String server, String url) { this.server = server; this.url = url; }
    }

    private static class ResolvedMedia {
        final String url;
        final String format;
        final String name;
        final String referer;
        final String cookie;
        final String userAgent;
        ResolvedMedia(String url, String format, String name) {
            this(url, format, name, "", "", "");
        }
        ResolvedMedia(String url, String format, String name, String referer, String cookie, String userAgent) {
            this.url = url; this.format = format; this.name = name;
            this.referer = safeStatic(referer); this.cookie = safeStatic(cookie); this.userAgent = safeStatic(userAgent);
        }
        private static String safeStatic(String value) { return value == null ? "" : value; }
    }

    private static class PlayerState {
        final String state;
        final long positionMs;
        final long durationMs;
        PlayerState(String state, long positionMs, long durationMs) {
            this.state = state; this.positionMs = positionMs; this.durationMs = durationMs;
        }
    }
}
