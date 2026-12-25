package com.spoon579.chromecards.game;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.CRC32;

/**
 * The web server on the Chromecast. Phones and the TV screen load their page
 * from here, then keep /events open to be told about every change straight away.
 */
public final class Server {

    /** Where the pages come from: the app's assets, or a folder when testing. */
    public interface Files {
        InputStream open(String name) throws IOException;
    }

    private static final int MAX_LINE = 8192, MAX_BODY = 4096;

    private final Room room;
    private final Files files;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "web");
        t.setDaemon(true);
        return t;
    });
    private ServerSocket socket;
    private volatile boolean running;

    public Server(Room room, Files files) {
        this.room = room;
        this.files = files;
    }

    public void start(int port) throws IOException {
        socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(port));
        running = true;
        room.setPages(fingerprint());
        pool.execute(this::accept);
        pool.execute(this::clock);
    }

    public void stop() {
        running = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
        pool.shutdownNow();
        room.save();
    }

    private String fingerprint() {
        CRC32 sum = new CRC32();
        for (String name : new String[]{"phone.html", "common.js", "common.css"}) {
            try {
                sum.update(read(name));
            } catch (IOException ignored) {
            }
        }
        return Long.toHexString(sum.getValue());
    }

    private void accept() {
        while (running) {
            try {
                Socket s = socket.accept();
                pool.execute(() -> handle(s));
            } catch (IOException | RuntimeException e) {
                if (!running) return;
            }
        }
    }

    private void clock() {
        int n = 0;
        while (running) {
            try {
                room.tick(System.currentTimeMillis());
                if (++n % 20 == 0) room.save();
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                e.printStackTrace();        // one bad tick mustn't stop the clock
            }
        }
    }

    private void handle(Socket s) {
        try (Socket c = s) {
            c.setSoTimeout(10000);
            c.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(c.getInputStream());
            OutputStream out = c.getOutputStream();
            String request = line(in);
            if (request == null) return;
            String[] parts = request.split(" ");
            if (parts.length < 2) return;
            int length = 0;
            for (String h = line(in); h != null && !h.isEmpty(); h = line(in)) {
                if (h.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                    length = Integer.parseInt(h.substring(15).trim());
                }
            }
            int q = parts[1].indexOf('?');
            String path = q < 0 ? parts[1] : parts[1].substring(0, q);
            if (parts[0].equals("GET")) {
                if (path.equals("/events")) {
                    events(out, form(q < 0 ? "" : parts[1].substring(q + 1)).get("token"));
                } else {
                    file(out, path);
                }
            } else if (parts[0].equals("POST") && length >= 0 && length <= MAX_BODY) {
                byte[] body = new byte[length];
                int got = 0;
                while (got < length) {
                    int n = in.read(body, got, length - got);
                    if (n < 0) return;
                    got += n;
                }
                post(out, path, form(new String(body, StandardCharsets.UTF_8)), c.getInetAddress().isLoopbackAddress());
            } else {
                send(out, "400 Bad Request", "text/plain", new byte[0]);
            }
        } catch (IOException | RuntimeException e) {
            // The phone went away or sent rubbish. Nothing to do.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0) return sb.length() == 0 ? null : sb.toString();
            if (c != '\r') sb.append((char) c);
            if (sb.length() > MAX_LINE) throw new IOException("line too long");
        }
        return sb.toString();
    }

    private static Map<String, String> form(String body) throws IOException {
        Map<String, String> out = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                out.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            }
        }
        return out;
    }

    private void post(OutputStream out, String path, Map<String, String> in, boolean local) throws IOException {
        long now = System.currentTimeMillis();
        String token = in.get("token");
        Map<String, Object> reply;
        try {
            switch (path) {
                case "/join":
                    reply = Json.obj("token", in.containsKey("seat")
                            ? room.reclaim(Game.number(in, "seat"), now) : room.join(in.get("name"), now));
                    break;
                case "/act":
                    room.act(token, in, now);
                    reply = Json.obj("ok", true);
                    break;
                case "/remote":
                    // Only the TV screen itself, which runs on the same device.
                    if (!local) throw new Rejected("Only the TV remote can do that.");
                    room.remote(in, now);
                    reply = Json.obj("ok", true);
                    break;
                case "/ping":
                    reply = Json.obj("ok", room.ping(token, now), "rev", room.rev());
                    break;
                default:
                    send(out, "404 Not Found", "text/plain", new byte[0]);
                    return;
            }
        } catch (Rejected e) {
            reply = Json.obj("error", e.getMessage());
        }
        send(out, "200 OK", "application/json", bytes(Json.write(reply)));
    }

    /** Sends the current view, then a new one every time anything changes. */
    private void events(OutputStream out, String token) throws IOException, InterruptedException {
        out.write(bytes("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n"
                + "Cache-Control: no-store\r\nConnection: close\r\n\r\nretry: 1000\n\n"));
        long sent = -1;
        while (running) {
            long rev = room.await(sent, 5000);
            out.write(bytes(rev == sent ? ":\n\n" : "data: " + room.view(token) + "\n\n"));
            out.flush();
            sent = rev;
        }
    }

    private void file(OutputStream out, String path) throws IOException {
        String name = path.equals("/") ? "phone.html" : path.equals("/tv") ? "tv.html" : path.substring(1);
        if (!name.matches("[a-z0-9-]+\\.(html|css|js|woff2)")) {
            send(out, "404 Not Found", "text/plain", bytes("Not found"));
            return;
        }
        byte[] data;
        try {
            data = read(name);
        } catch (IOException e) {
            send(out, "404 Not Found", "text/plain", bytes("Not found"));
            return;
        }
        String type = name.endsWith(".html") ? "text/html; charset=utf-8"
                : name.endsWith(".css") ? "text/css; charset=utf-8"
                : name.endsWith(".js") ? "text/javascript; charset=utf-8" : "font/woff2";
        send(out, "200 OK", type, data);
    }

    private byte[] read(String name) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (InputStream in = files.open(name)) {
            byte[] buffer = new byte[8192];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) data.write(buffer, 0, n);
        }
        return data.toByteArray();
    }

    private static void send(OutputStream out, String status, String type, byte[] body) throws IOException {
        out.write(bytes("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: "
                + body.length + "\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n"));
        out.write(body);
        out.flush();
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
