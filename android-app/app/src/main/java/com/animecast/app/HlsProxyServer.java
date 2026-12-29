package com.animecast.app;

import android.util.Base64;
import android.util.Log;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small HTTP proxy for HLS playlists and segments requested by the Roku. */
final class HlsProxyServer {
    private static final String TAG = "AnimeCastHlsProxy";
    private final ExecutorService clients = Executors.newCachedThreadPool();
    private volatile boolean running;
    private ServerSocket server;
    private Thread acceptThread;
    private String localIp;
    private final String rokuIp;

    HlsProxyServer(String rokuIp) { this.rokuIp = rokuIp; }

    synchronized void start() throws IOException {
        if (running) return;
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress("0.0.0.0", 0));
        localIp = findLocalIp();
        running = true;
        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket socket = server.accept();
                    socket.setSoTimeout(25000);
                    clients.execute(() -> handle(socket));
                } catch (IOException e) {
                    if (running) Log.w(TAG, "Accept failed", e);
                }
            }
        }, "AnimeCast-HLS-Accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    boolean isRunning() { return running && server != null && !server.isClosed(); }

    String proxyUrl(String mediaUrl, String referer) {
        if (!isRunning() || localIp == null) return null;
        String payload = mediaUrl + "\n" + (referer == null ? "" : referer);
        String token = Base64.encodeToString(payload.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return "http://" + localIp + ":" + server.getLocalPort() + "/p/" + token;
    }

    private String findLocalIp() throws IOException {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName(rokuIp), 8060);
            return socket.getLocalAddress().getHostAddress();
        }
    }

    private void handle(Socket client) {
        try (Socket s = client;
             InputStream in = s.getInputStream();
             OutputStream out = s.getOutputStream()) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII));
            String request = reader.readLine();
            if (request == null) return;
            String[] parts = request.split(" ");
            if (parts.length < 2 || !("GET".equals(parts[0]) || "HEAD".equals(parts[0]))) {
                respond(out, 405, "Method Not Allowed", "text/plain", new byte[0]);
                return;
            }
            String range = null;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0 && "range".equalsIgnoreCase(line.substring(0, colon)))
                    range = line.substring(colon + 1).trim();
            }
            String path = parts[1].split("\\?", 2)[0];
            if (!path.startsWith("/p/")) {
                respond(out, 404, "Not Found", "text/plain", new byte[0]);
                return;
            }
            String token = path.substring(3);
            byte[] decoded = Base64.decode(token, Base64.URL_SAFE | Base64.NO_WRAP);
            String payload = new String(decoded, StandardCharsets.UTF_8);
            int split = payload.indexOf('\n');
            if (split < 0) throw new IOException("Invalid proxy token");
            String target = payload.substring(0, split);
            String referer = payload.substring(split + 1);
            proxyRequest(out, parts[0], target, referer, range);
        } catch (Exception e) {
            Log.w(TAG, "Proxy request failed", e);
        }
    }

    private void proxyRequest(OutputStream out, String method, String address,
                              String referer, String range) throws IOException {
        HttpURLConnection upstream = null;
        try {
            upstream = (HttpURLConnection) new URL(address).openConnection();
            upstream.setInstanceFollowRedirects(true);
            upstream.setConnectTimeout(12000);
            upstream.setReadTimeout(25000);
            upstream.setRequestMethod(method);
            upstream.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36");
            upstream.setRequestProperty("Accept", "*/*");
            upstream.setRequestProperty("Accept-Encoding", "identity");
            if (referer != null && !referer.isEmpty()) {
                upstream.setRequestProperty("Referer", referer);
                try {
                    URL ref = new URL(referer);
                    upstream.setRequestProperty("Origin", ref.getProtocol() + "://" + ref.getAuthority());
                } catch (Exception ignored) {}
            }
            if (range != null) upstream.setRequestProperty("Range", range);
            int code = upstream.getResponseCode();
            InputStream source = code >= 400 ? upstream.getErrorStream() : upstream.getInputStream();
            if (source == null) {
                respond(out, code, "Upstream Error", "text/plain", new byte[0]);
                return;
            }
            String type = upstream.getContentType();
            String lowerType = type == null ? "" : type.toLowerCase();
            if ("GET".equals(method) && (lowerType.contains("mpegurl")
                    || address.toLowerCase().contains(".m3u8")
                    || address.toLowerCase().contains("/m3u8/"))) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                copy(source, buffer);
                String playlist = buffer.toString("UTF-8");
                if (playlist.trim().startsWith("#EXTM3U")) {
                    byte[] rewritten = rewritePlaylist(playlist, address, referer)
                            .getBytes(StandardCharsets.UTF_8);
                    writeHeaders(out, code, code == 206 ? "Partial Content" : "OK",
                            "application/vnd.apple.mpegurl", rewritten.length, null, true);
                    out.write(rewritten);
                    out.flush();
                    return;
                }
                byte[] bytes = buffer.toByteArray();
                writeHeaders(out, code, "OK", type == null ? "application/octet-stream" : type,
                        bytes.length, upstream.getHeaderField("Content-Range"), true);
                out.write(bytes);
                out.flush();
                return;
            }

            long length = upstream.getContentLengthLong();
            writeHeaders(out, code, code == 206 ? "Partial Content" : "OK",
                    type == null ? "application/octet-stream" : type, length,
                    upstream.getHeaderField("Content-Range"), true);
            if ("GET".equals(method)) copy(source, out);
            out.flush();
        } catch (Exception e) {
            Log.w(TAG, "Upstream failed: " + address, e);
            try { respond(out, 502, "Bad Gateway", "text/plain", new byte[0]); }
            catch (Exception ignored) {}
        } finally {
            if (upstream != null) upstream.disconnect();
        }
    }

    private String rewritePlaylist(String playlist, String currentUrl, String parentReferer) {
        StringBuilder result = new StringBuilder();
        String[] lines = playlist.split("\\r?\\n", -1);
        Pattern uriAttribute = Pattern.compile("URI=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
        for (String line : lines) {
            String updated = line;
            if (line.startsWith("#")) {
                Matcher matcher = uriAttribute.matcher(line);
                StringBuffer sb = new StringBuffer();
                while (matcher.find()) {
                    String replacement = proxyUrl(resolve(currentUrl, matcher.group(1)), currentUrl);
                    matcher.appendReplacement(sb, Matcher.quoteReplacement("URI=\"" + replacement + "\""));
                }
                matcher.appendTail(sb);
                updated = sb.toString();
            } else if (!line.trim().isEmpty()) {
                updated = proxyUrl(resolve(currentUrl, line.trim()), currentUrl);
            }
            result.append(updated).append("\n");
        }
        return result.toString();
    }

    private String resolve(String base, String child) {
        try { return new URL(new URL(base), child).toExternalForm(); }
        catch (Exception e) { return child; }
    }

    private void writeHeaders(OutputStream out, int code, String reason, String type,
                              long length, String contentRange, boolean cors) throws IOException {
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(code).append(" ").append(reason).append("\r\n");
        h.append("Content-Type: ").append(type).append("\r\n");
        if (length >= 0) h.append("Content-Length: ").append(length).append("\r\n");
        if (contentRange != null) h.append("Content-Range: ").append(contentRange).append("\r\n");
        h.append("Accept-Ranges: bytes\r\nConnection: close\r\n");
        if (cors) h.append("Access-Control-Allow-Origin: *\r\n");
        h.append("\r\n");
        out.write(h.toString().getBytes(StandardCharsets.US_ASCII));
    }

    private void respond(OutputStream out, int code, String reason, String type, byte[] body)
            throws IOException {
        writeHeaders(out, code, reason, type, body.length, null, true);
        out.write(body);
        out.flush();
    }

    private void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[32768];
        int count;
        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
    }

    synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        clients.shutdownNow();
    }
}
