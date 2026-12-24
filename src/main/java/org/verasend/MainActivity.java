package org.verasend;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.zip.*;

public class MainActivity extends Activity {
    private EditText address, pin;
    private TextView status;
    private final List<ApplicationInfo> apps = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private boolean busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);
        root.setFitsSystemWindows(true);
        address = field("العنوان الظاهر على الجهاز، مثل 192.168.1.5:8080", InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(getPreferences(0).getString("address", ""));
        pin = field("رمز PIN", InputType.TYPE_CLASS_NUMBER);
        Button pick = new Button(this);
        pick.setText("اختيار ملف APK من التخزين");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");
            startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE), 1);
        });
        status = new TextView(this);
        status.setText("جارٍ فحص التطبيقات…");
        ListView list = new ListView(this);
        root.addView(address); root.addView(pin); root.addView(pick); root.addView(status);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        list.setOnItemClickListener((p, v, pos, id) -> {
            ApplicationInfo a = apps.get(pos);
            File f = new File(a.sourceDir);
            send(names.get(pos), a.packageName + ".apk", f.length(), () -> new FileInputStream(f));
        });
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> found = pm.getInstalledApplications(0);
            found.sort(new ApplicationInfo.DisplayNameComparator(pm));
            List<ApplicationInfo> ok = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (ApplicationInfo a : found) {
                if ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || a.packageName.equals(getPackageName())) continue;
                if (!compatible(a)) continue;
                ok.add(a);
                labels.add(a.loadLabel(pm).toString());
            }
            runOnUiThread(() -> {
                apps.addAll(ok); names.addAll(labels);
                list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
                status.setText("تطبيقات قد تعمل على veraDroid: " + ok.size() + " — اضغط للإرسال");
            });
        }).start();
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT == type ? type : (type == InputType.TYPE_CLASS_NUMBER ? type : InputType.TYPE_CLASS_TEXT | type));
        return e;
    }

    // Android 7.1 (API 25), 32-bit ARM, single APK only
    private boolean compatible(ApplicationInfo a) {
        if (a.minSdkVersion > 25 || a.splitSourceDirs != null) return false;
        try (ZipFile z = new ZipFile(a.sourceDir)) {
            boolean hasLibs = false;
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements();) {
                String n = e.nextElement().getName();
                if (!n.startsWith("lib/")) continue;
                if (n.startsWith("lib/armeabi")) return true;
                hasLibs = true;
            }
            return !hasLibs;
        } catch (IOException e) { return false; }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (res != RESULT_OK || data == null) return;
        Uri u = data.getData();
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c == null || !c.moveToFirst()) return;
            String name = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME));
            long size = c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE));
            if (!name.toLowerCase(Locale.ROOT).endsWith(".apk")) { status.setText("اختر ملفاً ينتهي بـ .apk"); return; }
            send(name, name, size, () -> getContentResolver().openInputStream(u));
        }
    }

    private interface Source { InputStream open() throws IOException; }

    private void send(String label, String fileName, long size, Source src) {
        if (busy) return;
        busy = true;
        String host = address.getText().toString().trim().replaceFirst("^https?://", "").replaceAll("/.*$", "");
        String code = pin.getText().toString().trim();
        getPreferences(0).edit().putString("address", host).apply();
        status.setText("جارٍ إرسال " + label + "…");
        new Thread(() -> {
            String msg;
            try {
                String base = "http://" + host;
                HttpURLConnection c = open(base + "/login", null);
                c.setDoOutput(true);
                try (OutputStream o = c.getOutputStream()) { o.write(("pin=" + URLEncoder.encode(code, "UTF-8")).getBytes("UTF-8")); }
                JSONObject login = read(c);
                if (!login.optBoolean("ok")) throw new IOException(login.optString("msg", "رمز PIN غير صحيح"));
                StringBuilder cookie = new StringBuilder();
                List<String> set = c.getHeaderFields().get("Set-Cookie");
                if (set == null) set = c.getHeaderFields().get("set-cookie");
                if (set != null) for (String s : set) cookie.append(s.split(";")[0]).append("; ");
                String token = read(open(base + "/api/state", cookie.toString())).optString("token");

                String bound = "verasend" + System.nanoTime();
                byte[] head = ("--" + bound + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                        + fileName.replaceAll("[\"\r\n]", "_") + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8");
                byte[] tail = ("\r\n--" + bound + "--\r\n").getBytes("UTF-8");
                HttpURLConnection up = open(base + "/api/upload?to=books", cookie.toString());
                up.setRequestProperty("X-VD-Token", token);
                up.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + bound);
                up.setDoOutput(true);
                up.setFixedLengthStreamingMode(head.length + size + tail.length);
                try (InputStream in = src.open(); OutputStream o = up.getOutputStream()) {
                    o.write(head);
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0;) o.write(buf, 0, n);
                    o.write(tail);
                }
                JSONObject j = read(up);
                JSONObject r = j.optJSONArray("results") == null ? new JSONObject() : j.optJSONArray("results").optJSONObject(0);
                if (r == null) r = new JSONObject();
                boolean good = j.optBoolean("ok") && r.optBoolean("ok", true) && !"error".equals(r.optString("state"));
                msg = good ? "وصل " + label + " إلى الجهاز. تابع حالة التثبيت عليه."
                           : "فشل: " + r.optString("msg", j.optString("msg"));
            } catch (Exception e) {
                msg = "فشل: " + e.getMessage();
            }
            String done = msg;
            runOnUiThread(() -> { busy = false; status.setText(done); });
        }).start();
    }

    private HttpURLConnection open(String url, String cookie) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(180000);
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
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
