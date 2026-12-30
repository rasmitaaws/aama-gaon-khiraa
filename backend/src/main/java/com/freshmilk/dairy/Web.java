package com.freshmilk.dairy;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.regex.*;

/** Serves the React screens and the API. */
class Web {
    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8", "css", "text/css; charset=utf-8", "png", "image/png", "webmanifest", "application/manifest+json");
    private static final Pattern SID = Pattern.compile("(?:^|;\\s*)sid=([0-9a-f]{64})");
    private final Api api; private final boolean proxy; private final String site; private final Map<String, byte[]> files = new HashMap<>();

    /** site: the public address when the screens are hosted somewhere else, such as Netlify. */
    Web(Api api, Path dir, boolean proxy, String site) throws IOException {
        this.api = api; this.proxy = proxy; this.site = site.replaceFirst("^https?://", "").replaceFirst("/.*$", "");
        try (var s = Files.list(dir)) { for (Path p : s.filter(Files::isRegularFile).toList()) if (TYPES.containsKey(ext(p.toString()))) files.put("/" + p.getFileName(), Files.readAllBytes(p)); }
        if (!files.containsKey("/index.html")) throw new IOException("No index.html in " + dir.toAbsolutePath() + ". Build the frontend first.");
    }
    private static String ext(String name) { return name.substring(name.lastIndexOf('.') + 1); }

    HttpServer start(int port) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(port), 100);
        s.setExecutor(Executors.newVirtualThreadPerTaskExecutor()); s.createContext("/", this::handle); s.start();
        return s;
    }
    private void handle(HttpExchange x) throws IOException {
        try (x) {
            var h = x.getResponseHeaders();
            h.set("X-Content-Type-Options", "nosniff"); h.set("Referrer-Policy", "same-origin"); h.set("X-Frame-Options", "DENY"); h.set("Cache-Control", "no-cache");
            h.set("Content-Security-Policy", "default-src 'none'; script-src 'self'; connect-src 'self'; manifest-src 'self'; worker-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src https://fonts.gstatic.com; form-action 'self'; base-uri 'none'; frame-ancestors 'none'");
            String path = x.getRequestURI().getPath(), method = x.getRequestMethod();
            if (path.startsWith("/api/") && method.equals("POST")) { api(x, path.substring(5)); return; }
            if (path.equals("/health")) { json(x, 200, Map.of("ok", true)); return; }
            byte[] f = files.get(path.equals("/") ? "/index.html" : path);
            if (f == null || !(method.equals("GET") || method.equals("HEAD"))) { x.sendResponseHeaders(404, -1); return; }
            h.set("Content-Type", TYPES.get(ext(path.equals("/") ? "index.html" : path)));
            if (method.equals("HEAD")) x.sendResponseHeaders(200, -1); else { x.sendResponseHeaders(200, f.length); x.getResponseBody().write(f); }
        }
    }
    private void api(HttpExchange x, String action) throws IOException {
        try {
            var q = x.getRequestHeaders(); String origin = q.getFirst("Origin"), type = q.getFirst("Content-Type");
            // JSON from our own pages only, so other websites cannot act as a signed-in person.
            if (type == null || !type.startsWith("application/json")) { json(x, 415, Map.of("error", "Send JSON.")); return; }
            if (origin != null && !sameSite(origin, q.getFirst("Host")) && (site.isEmpty() || !sameSite(origin, site))) { json(x, 403, Map.of("error", "Wrong site.")); return; }
            byte[] body = x.getRequestBody().readNBytes(200_001);
            if (body.length > 200_000) { json(x, 413, Map.of("error", "Too much data.")); return; }
            Map<String, Object> data;
            try { @SuppressWarnings("unchecked") Map<String, Object> m = Db.GSON.fromJson(new String(body, StandardCharsets.UTF_8), LinkedHashMap.class); data = m == null ? Map.of() : m; }
            catch (JsonParseException e) { json(x, 400, Map.of("error", "Bad request.")); return; }
            Matcher m = SID.matcher(String.valueOf(q.getFirst("Cookie")));
            String forwarded = q.getFirst("X-Forwarded-For"), netlify = q.getFirst("X-Nf-Client-Connection-Ip"), ip = proxy && netlify != null && !site.isEmpty() ? netlify : proxy && forwarded != null ? forwarded.substring(forwarded.lastIndexOf(',') + 1).trim() : x.getRemoteAddress().getAddress().getHostAddress();
            Api.Reply r = api.call(action, data, m.find() ? m.group(1) : null, ip);
            if (r.token() != null) x.getResponseHeaders().set("Set-Cookie", "sid=" + r.token() + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + r.days() * 86400 + (proxy && "https".equals(q.getFirst("X-Forwarded-Proto")) ? "; Secure" : ""));
            json(x, 200, r.body());
        } catch (UserError e) {
            json(x, 400, Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            e.printStackTrace(); json(x, 500, Map.of("error", "Something went wrong on our side. Nothing was saved. Try again."));
        }
    }
    private static boolean sameSite(String origin, String host) { try { return new URI(origin).getAuthority().equalsIgnoreCase(host); } catch (URISyntaxException | NullPointerException e) { return false; } }
    private static void json(HttpExchange x, int code, Object body) throws IOException {
        byte[] b = Db.GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8"); x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(code, b.length); x.getResponseBody().write(b);
    }
}
