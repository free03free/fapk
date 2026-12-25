package org.verasend;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.util.*;

/** veraDroid admin page client. */
class Kindle {
    interface Progress { void at(int percent); }
    volatile boolean cancelled;
    private volatile HttpURLConnection active;
    private final String base;
    private String cookie = "", token = "";

    Kindle(String address) {
        base = "http://" + address.trim().replaceFirst("^https?://", "").replaceAll("/.*$", "");
    }

    void cancel() {
        cancelled = true;
        HttpURLConnection c = active;
        if (c != null) new Thread(c::disconnect).start();
    }

    void login(String pin) throws Exception {
        HttpURLConnection c = open("/login");
        c.setDoOutput(true);
        try (OutputStream o = c.getOutputStream()) { o.write(("pin=" + URLEncoder.encode(pin, "UTF-8")).getBytes("UTF-8")); }
        JSONObject j = read(c);
        if (!j.optBoolean("ok")) throw new IOException(j.optString("msg", "رمز PIN غير صحيح"));
        for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet())
            if ("set-cookie".equalsIgnoreCase(h.getKey()))
                for (String s : h.getValue()) cookie += s.split(";")[0] + "; ";
    }

    String cookies() { return cookie; }

    void fetchToken() throws Exception { token = read(open("/api/state")).optString("token"); }

    JSONObject get(String path) throws Exception { return read(open(path)); }

    /** Like the admin page: same-origin headers, and one retry when the token is stale. */
    JSONObject post(String path, JSONObject body) throws Exception {
        JSONObject j = send(path, body);
        if (j.optInt("_s") == 403 && j.optBoolean("csrf")) {
            fetchToken();
            j = send(path, body);
        }
        return j;
    }

    private JSONObject send(String path, JSONObject body) throws Exception {
        HttpURLConnection c = open(path);
        c.setRequestProperty("Origin", base);
        c.setRequestProperty("X-VD-Token", token);
        c.setRequestProperty("Content-Type", "application/json");
        c.setDoOutput(true);
        try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
        JSONObject j = read(c);
        return j.put("_s", c.getResponseCode());
    }

    /** Streams to a temporary file first, so a broken transfer leaves nothing behind. */
    void download(String path, File target) throws Exception {
        HttpURLConnection c = open(path);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        File part = new File(target.getPath() + ".part");
        long total = 0;
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; total += n) out.write(buf, 0, n);
        }
        long expected = c.getContentLengthLong();
        if ((expected >= 0 && total != expected) || !part.renameTo(target)) {
            part.delete();
            throw new IOException("لم يكتمل التنزيل");
        }
    }

    byte[] bytes(String path) throws Exception {
        HttpURLConnection c = open(path);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0;) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    void upload(File file, String name, String to, Progress progress) throws Exception {
        String token = read(open("/api/state")).optString("token");
        String bound = "verasend" + System.nanoTime();
        byte[] head = ("--" + bound + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + name.replaceAll("[\"\r\n]", "_") + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8");
        byte[] tail = ("\r\n--" + bound + "--\r\n").getBytes("UTF-8");
        if (cancelled) throw new IOException();
        HttpURLConnection c = open("/api/upload?to=" + to);
        active = c;
        c.setRequestProperty("X-VD-Token", token);
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + bound);
        c.setDoOutput(true);
        long size = file.length();
        c.setFixedLengthStreamingMode(head.length + size + tail.length);
        try (InputStream in = new FileInputStream(file); OutputStream o = c.getOutputStream()) {
            o.write(head);
            byte[] buf = new byte[65536];
            long sent = 0;
            int last = -1;
            for (int n; (n = in.read(buf)) > 0;) {
                if (cancelled) throw new IOException();
                o.write(buf, 0, n);
                sent += n;
                int p = (int) (sent * 100 / Math.max(1, size));
                if (p != last) progress.at(last = p);
            }
            o.write(tail);
        }
        JSONObject j = read(c);
        JSONObject r = j.optJSONArray("results") == null ? null : j.optJSONArray("results").optJSONObject(0);
        if (!j.optBoolean("ok") || (r != null && (!r.optBoolean("ok", true) || "error".equals(r.optString("state")))))
            throw new IOException(r != null ? r.optString("msg", "رفض الجهاز الملف") : j.optString("msg", "رفض الجهاز الملف"));
    }

    private HttpURLConnection open(String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(180000);
        c.setRequestProperty("Cookie", cookie);
        return c;
    }

    private JSONObject read(HttpURLConnection c) throws Exception {
        InputStream in = c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream();
        if (in == null) throw new IOException("HTTP " + c.getResponseCode());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0;) out.write(buf, 0, n);
        return new JSONObject(out.toString("UTF-8"));
    }
}
