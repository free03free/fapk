package org.verasend;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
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
    private volatile boolean cancelled;
    private volatile HttpURLConnection active;
    private ProgressBar bar;
    private Button cancel;
    private final List<ApplicationInfo> all = new ArrayList<>();
    private final List<String> allNames = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private final Map<String, String> details = new HashMap<>();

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
        EditText search = field("بحث عن تطبيق", InputType.TYPE_CLASS_TEXT);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setVisibility(View.GONE);
        cancel = new Button(this);
        cancel.setText("إلغاء الإرسال");
        cancel.setVisibility(View.GONE);
        cancel.setOnClickListener(v -> {
            cancelled = true;
            HttpURLConnection c = active;
            if (c != null) new Thread(c::disconnect).start();
        });
        root.addView(address); root.addView(pin); root.addView(pick); root.addView(search);
        root.addView(status); root.addView(bar); root.addView(cancel);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        list.setOnItemClickListener((p, v, pos, id) -> {
            ApplicationInfo a = apps.get(pos);
            File f = new File(a.sourceDir);
            confirm(names.get(pos), a, f.length(), a.packageName + ".apk", () -> new FileInputStream(f));
        });
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> found = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            found.sort(new ApplicationInfo.DisplayNameComparator(pm));
            List<ApplicationInfo> ok = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (ApplicationInfo a : found) {
                if ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || a.packageName.equals(getPackageName())) continue;
                if (!compatible(a)) continue;
                ok.add(a);
                labels.add(a.loadLabel(pm).toString());
                String version = "?";
                try { version = pm.getPackageInfo(a.packageName, 0).versionName; }
                catch (PackageManager.NameNotFoundException ignored) {}
                boolean google = a.metaData != null && a.metaData.containsKey("com.google.android.gms.version");
                details.put(a.packageName, "الإصدار: " + version
                        + "  •  الحجم: " + android.text.format.Formatter.formatFileSize(this, new File(a.sourceDir).length())
                        + "\nأدنى API: " + a.minSdkVersion + "  •  " + (google ? "⚠️ خدمات Google" : "✅ مرشح للعمل")
                        + "\n" + a.packageName);
            }
            runOnUiThread(() -> {
                all.addAll(ok); allNames.addAll(labels);
                apps.addAll(ok); names.addAll(labels);
                adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, names) {
                    @Override public View getView(int pos, View v, ViewGroup parent) {
                        TextView t = (TextView) super.getView(pos, v, parent);
                        ApplicationInfo app = apps.get(pos);
                        android.text.SpannableString text = new android.text.SpannableString(
                                names.get(pos) + "\n" + details.get(app.packageName));
                        text.setSpan(new android.text.style.RelativeSizeSpan(0.75f), names.get(pos).length(), text.length(), 0);
                        t.setText(text);
                        int px = (int) (56 * getResources().getDisplayMetrics().density);
                        android.graphics.drawable.Drawable icon = app.loadIcon(pm);
                        icon.setBounds(0, 0, px, px);
                        t.setCompoundDrawablesRelative(icon, null, null, null);
                        t.setCompoundDrawablePadding(32);
                        t.setPadding(0, 20, 0, 20);
                        return t;
                    }
                };
                list.setAdapter(adapter);
                search.addTextChangedListener(new TextWatcher() {
                    public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
                    public void onTextChanged(CharSequence c, int a, int b, int d) {}
                    public void afterTextChanged(Editable q) {
                        String key = q.toString().toLowerCase(Locale.ROOT);
                        apps.clear(); names.clear();
                        for (int i = 0; i < all.size(); i++)
                            if (allNames.get(i).toLowerCase(Locale.ROOT).contains(key)) {
                                apps.add(all.get(i)); names.add(allNames.get(i));
                            }
                        adapter.notifyDataSetChanged();
                    }
                });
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
        if (res != RESULT_OK || data == null || busy) return;
        Uri u = data.getData();
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c == null || !c.moveToFirst()) return;
            String name = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME));
            long size = c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE));
            if (!name.toLowerCase(Locale.ROOT).endsWith(".apk")) { status.setText("اختر ملفاً ينتهي بـ .apk"); return; }
            status.setText("جارٍ فحص الملف…");
            new Thread(() -> {
                File tmp = new File(getCacheDir(), "picked.apk");
                ApplicationInfo a = null;
                try (InputStream in = getContentResolver().openInputStream(u); OutputStream o = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0;) o.write(buf, 0, n);
                    android.content.pm.PackageInfo info = getPackageManager()
                            .getPackageArchiveInfo(tmp.getPath(), PackageManager.GET_META_DATA);
                    if (info != null) {
                        a = info.applicationInfo;
                        a.sourceDir = tmp.getPath();
                    }
                } catch (IOException e) { a = null; }
                ApplicationInfo found = a;
                runOnUiThread(() -> {
                    if (found == null) status.setText("تعذرت قراءة الملف، فقد يكون تالفاً أو ليس APK");
                    else confirm(name, found, tmp.length(), name, () -> new FileInputStream(tmp));
                });
            }).start();
        }
    }

    private void confirm(String label, ApplicationInfo a, long size, String fileName, Source src) {
        if (busy) { status.setText("انتظر انتهاء الإرسال الحالي"); return; }
        boolean fits = compatible(a);
        boolean google = false;
        try {
            ApplicationInfo full = a.sourceDir.startsWith(getCacheDir().getPath()) ? a
                    : getPackageManager().getApplicationInfo(a.packageName, PackageManager.GET_META_DATA);
            google = full.metaData != null && full.metaData.containsKey("com.google.android.gms.version");
        } catch (PackageManager.NameNotFoundException ignored) {}
        String verdict = !fits ? (a.minSdkVersion > 25 ? "❌ غير متوافق: يتطلب Android أحدث من 7.1"
                        : "❌ غير متوافق: لا يدعم ARM 32-bit أو أنه مقسم")
                : google ? "⚠️ قد لا يعمل: يستخدم خدمات Google" : "✅ مرشح للعمل (غير مضمون)";
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(label)
                .setMessage(verdict + "\nالحجم: " + android.text.format.Formatter.formatFileSize(this, size))
                .setNegativeButton("إلغاء", null);
        if (fits) d.setPositiveButton("إرسال وتثبيت", (x, w) -> send(label, fileName, size, src));
        d.show();
        status.setText(verdict);
    }

    private interface Source { InputStream open() throws IOException; }

    private void send(String label, String fileName, long size, Source src) {
        if (busy) return;
        busy = true;
        cancelled = false;
        bar.setProgress(0);
        bar.setVisibility(View.VISIBLE);
        cancel.setVisibility(View.VISIBLE);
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
                if (cancelled) throw new IOException();
                HttpURLConnection up = open(base + "/api/upload?to=books", cookie.toString());
                active = up;
                up.setRequestProperty("X-VD-Token", token);
                up.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + bound);
                up.setDoOutput(true);
                up.setFixedLengthStreamingMode(head.length + size + tail.length);
                try (InputStream in = src.open(); OutputStream o = up.getOutputStream()) {
                    o.write(head);
                    byte[] buf = new byte[65536];
                    long sent = 0;
                    for (int n; (n = in.read(buf)) > 0;) {
                        if (cancelled) throw new IOException();
                        o.write(buf, 0, n);
                        sent += n;
                        int percent = (int) (sent * 100 / Math.max(1, size));
                        runOnUiThread(() -> bar.setProgress(percent));
                    }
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
            String done = cancelled ? "أُلغي الإرسال" : msg;
            active = null;
            runOnUiThread(() -> {
                busy = false;
                bar.setVisibility(View.GONE);
                cancel.setVisibility(View.GONE);
                status.setText(done);
            });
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
