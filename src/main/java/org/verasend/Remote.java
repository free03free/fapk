package org.verasend;

import android.app.AlertDialog;
import android.graphics.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.*;

/** Apps installed on the veraDroid device, managed through its admin page API. */
class Remote {
    private final MainActivity a;
    private DeviceFiles files;
    private Memory memory;
    private int view; // 0 apps, 1 files, 3 memory
    private final List<JSONObject> all = new ArrayList<>(), rows = new ArrayList<>();
    private final Map<String, Bitmap> icons = new ConcurrentHashMap<>();
    private final Set<String> asked = new HashSet<>();
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final ExecutorService images = Executors.newSingleThreadExecutor();
    private volatile Kindle session;
    private String key = "", query = "";
    private boolean system;
    private BaseAdapter adapter;
    TextView count;

    Remote(MainActivity activity) { a = activity; }

    boolean back() { return view == 1 && files.back(); }

    interface Call { JSONObject run(Kindle k) throws Exception; }
    interface Done { void got(JSONObject j); }

    void request(Call call, Done done) {
        String address = a.prefs.getString("address", ""), pin = a.prefs.getString("pin", "");
        if (!a.prefs.getBoolean("service", true)) { count.setText("خدمة الإرسال متوقفة من الإعدادات"); a.toast("خدمة الإرسال متوقفة"); return; }
        if (address.isEmpty() || pin.isEmpty()) { count.setText("أدخل العنوان ورمز PIN في الإعدادات"); return; }
        net.execute(() -> {
            try {
                if (session == null || !key.equals(address + pin)) {
                    Kindle k = new Kindle(address);
                    k.login(pin);
                    k.fetchToken();
                    session = k;
                    key = address + pin;
                }
                JSONObject j = call.run(session);
                a.runOnUiThread(() -> done.got(j));
            } catch (Exception e) {
                session = null;
                a.runOnUiThread(() -> { count.setText("❌ تعذر الاتصال: " + e.getMessage()); a.toast("تعذر تنفيذ الأمر"); });
            }
        });
    }

    void show() {
        a.content.removeAllViews();
        if (files == null) files = new DeviceFiles(a, this);
        if (memory == null) memory = new Memory(a, this);
        LinearLayout sections = new LinearLayout(a);
        String[] labels = {"📦 التطبيقات", "🗂 الملفات", "ℹ️ نظرة عامة"};
        for (int i = 0; i < 3; i++) {
            int n = i;
            Button b = a.button(labels[i], v -> { if (n == 2) overview(); else { view = n; show(); } });
            b.setAlpha(n == view || n == 2 ? 1f : 0.55f);
            sections.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        a.content.addView(sections);
        Button ram = a.button("🧠 استهلاك الرام والمعالج", v -> { view = 3; show(); });
        ram.setAlpha(view == 3 ? 1f : 0.55f);
        a.content.addView(ram);
        a.content.addView(a.button("📋 تقرير التشخيص", v -> Report.open(a)));
        if (view == 1) { files.show(a.content); return; }
        if (view == 3) { memory.show(a.content); return; }
        LinearLayout tools = new LinearLayout(a);
        tools.addView(a.button("🔄 تحديث", v -> load()), new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(a.button(system ? "إخفاء تطبيقات النظام" : "إظهار تطبيقات النظام", v -> { system = !system; show(); }),
                new LinearLayout.LayoutParams(0, -2, 1));
        a.content.addView(tools);
        EditText search = new EditText(a);
        search.setHint("🔍 بحث");
        search.setSingleLine();
        search.setText(query);
        a.style(search);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            public void onTextChanged(CharSequence s, int x, int y, int z) {}
            public void afterTextChanged(Editable e) { query = e.toString(); filter(); }
        });
        a.content.addView(search);
        count = a.text("", 13, Color.GRAY);
        a.content.addView(count);
        adapter = new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) { return row(rows.get(i)); }
        };
        ListView list = new ListView(a);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> menu(rows.get(i)));
        a.content.addView(list);
        load();
    }

    private void overview() {
        request(k -> k.get("/api/overview"), j -> {
            JSONObject h = j.optJSONObject("hostinfo");
            if (h == null) h = new JSONObject();
            new AlertDialog.Builder(a).setTitle("نظرة عامة")
                    .setMessage("الطراز: " + h.optString("model", "—") + "\nبرنامج Kindle: " + h.optString("firmware", "—")
                            + "\nVeraDroid: " + h.optString("vdversion", "—") + "\nAndroid: " + j.optString("android", "—")
                            + "\nحالة Android: " + ("1".equals(h.optString("frozen")) ? "مجمّد" : "يعمل")
                            + "\nSSH: " + (j.optBoolean("sshRunning") ? "يعمل" : "متوقف"))
                    .setPositiveButton("إغلاق", null)
                    .setNeutralButton("⚙️ العمليات", (d, w) -> processes())
                    .setNegativeButton("📄 السجل", (d, w) -> logs()).show();
        });
    }

    private void processes() {
        request(k -> k.get("/api/procs"), j -> {
            JSONArray found = j.optJSONArray("procs");
            if (found == null) { a.toast(j.optString("msg", "تعذرت القراءة")); return; }
            List<JSONObject> list = new ArrayList<>();
            for (int i = 0; i < found.length(); i++) list.add(found.optJSONObject(i));
            list.sort((x, y) -> Long.compare(y.optLong("pss", y.optLong("rss")), x.optLong("pss", x.optLong("rss"))));
            String[] lines = new String[list.size()];
            for (int i = 0; i < lines.length; i++) {
                JSONObject p = list.get(i);
                lines[i] = p.optString("name") + "\n" + p.optLong("pss", p.optLong("rss")) / 1024 + " MB  •  CPU " + p.optString("cpu", "0") + "%";
            }
            new AlertDialog.Builder(a).setTitle("العمليات (اضغط تطبيقاً لإيقافه)").setItems(lines, (d, i) -> {
                JSONObject p = list.get(i);
                String pkg = p.optString("pkg");
                if (!p.optBoolean("app") || pkg.isEmpty() || pkg.startsWith("com.veradroid")) { a.toast("عملية نظام لا يمكن إيقافها"); return; }
                new AlertDialog.Builder(a).setTitle("إيقاف " + p.optString("name"))
                        .setMessage("سيضيع المحتوى غير المحفوظ.")
                        .setPositiveButton("إيقاف", (x, w) -> send("/api/app/stop", pkg))
                        .setNegativeButton("إلغاء", null).show();
            }).setNegativeButton("إغلاق", null).show();
        });
    }

    private void logs() {
        String[] names = {"تشغيل VeraDroid", "التحديث التلقائي", "SSH", "فحص القرص"};
        String[] codes = {"main", "update", "ssh", "fsck"};
        new AlertDialog.Builder(a).setTitle("السجل").setItems(names, (d, i) ->
                request(k -> k.get("/api/log?which=" + codes[i] + "&n=200"), j -> {
                    TextView text = a.text(j.optBoolean("ok") ? j.optString("text") : j.optString("msg", "فشل"), 11, a.ink());
                    text.setTextIsSelectable(true);
                    text.setTextDirection(View.TEXT_DIRECTION_LTR);
                    ScrollView scroll = new ScrollView(a);
                    scroll.addView(text);
                    new AlertDialog.Builder(a).setTitle(names[i]).setView(scroll).setPositiveButton("إغلاق", null).show();
                })).show();
    }

    private void load() {
        all.clear();
        filter();
        count.setText("جارٍ الاتصال بالجهاز…");
        String path = "/api/apps2?system=" + (system ? 1 : 0);
        request(k -> k.get(path), j -> {
            JSONArray list = j.optJSONArray("apps");
            if (list == null) { session = null; count.setText("❌ " + j.optString("msg", "رد غير متوقع من الجهاز")); return; }
            all.clear();
            for (int i = 0; i < list.length(); i++) all.add(list.optJSONObject(i));
            filter();
        });
    }

    private void filter() {
        rows.clear();
        String q = query.toLowerCase(Locale.ROOT);
        for (JSONObject o : all)
            if ((o.optString("label") + " " + o.optString("pkg")).toLowerCase(Locale.ROOT).contains(q)) rows.add(o);
        rows.sort((x, y) -> x.optString("label").compareToIgnoreCase(y.optString("label")));
        count.setText(rows.size() + " تطبيق على الجهاز");
        adapter.notifyDataSetChanged();
    }

    /** Puts the app's icon into the view, fetching it from the device once. */
    void icon(String pkg, ImageView target) {
        target.setTag(pkg);
        Bitmap ready = icons.get(pkg);
        if (ready != null) { target.setImageBitmap(ready); return; }
        Kindle k = session;
        if (k == null) return;
        images.execute(() -> {
            try {
                Bitmap bitmap = icons.get(pkg);
                if (bitmap == null) {
                    byte[] b = k.bytes("/api/icon?pkg=" + URLEncoder.encode(pkg, "UTF-8"));
                    bitmap = BitmapFactory.decodeByteArray(b, 0, b.length);
                }
                if (bitmap == null) return;
                icons.put(pkg, bitmap);
                Bitmap result = bitmap;
                a.runOnUiThread(() -> { if (pkg.equals(target.getTag())) target.setImageBitmap(result); });
            } catch (Exception ignored) {}
        });
    }

    private View row(JSONObject o) {
        String pkg = o.optString("pkg");
        LinearLayout row = new LinearLayout(a);
        row.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(a.round(a.surface(), 16));
        ImageView image = new ImageView(a);
        Bitmap icon = icons.get(pkg);
        if (icon != null) image.setImageBitmap(icon);
        else {
            image.setImageResource(android.R.drawable.sym_def_app_icon);
            Kindle k = session;
            if (k != null && asked.add(pkg)) images.execute(() -> {
                try {
                    byte[] b = k.bytes("/api/icon?pkg=" + URLEncoder.encode(pkg, "UTF-8"));
                    Bitmap bitmap = BitmapFactory.decodeByteArray(b, 0, b.length);
                    if (bitmap == null) return;
                    icons.put(pkg, bitmap);
                    a.runOnUiThread(() -> adapter.notifyDataSetChanged());
                } catch (Exception ignored) {}
            });
        }
        row.addView(image, new LinearLayout.LayoutParams(a.dp(48), a.dp(48)));
        long size = o.optLong("apk") + o.optLong("data") + o.optLong("cache");
        String info = o.optString("label") + "\nالإصدار " + o.optString("version")
                + (size > 0 ? "  •  " + android.text.format.Formatter.formatFileSize(a, size) : "")
                + (o.optBoolean("running") ? "  •  🟢 يعمل" : "") + (o.optBoolean("enabled", true) ? "" : "  •  معطل")
                + "\n" + pkg;
        row.addView(a.text(info, 14, a.ink()), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout outer = new LinearLayout(a);
        outer.setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3));
        outer.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return outer;
    }

    private void menu(JSONObject o) {
        boolean launch = o.optBoolean("launch"), self = o.optBoolean("self");
        List<String> names = new ArrayList<>(), paths = new ArrayList<>();
        if (launch && !self) { names.add("▶️ فتح على الجهاز"); paths.add("/api/open"); }
        if (!self && !o.optBoolean("persistent")) { names.add("⏹ إيقاف إجباري"); paths.add("/api/app/stop"); }
        names.add("🧹 مسح الذاكرة المؤقتة"); paths.add("/api/app/clearcache");
        names.add("⚡ تحسين"); paths.add("/api/app/compile");
        if (launch) { names.add("🔆 إعدادات العرض (على الجهاز)"); paths.add("/api/app/display"); }
        if (!self && !o.optBoolean("system")) { names.add("🗑️ إلغاء التثبيت"); paths.add("/api/uninstall"); }
        new AlertDialog.Builder(a).setTitle(o.optString("label"))
                .setItems(names.toArray(new String[0]), (d, i) -> {
                    String path = paths.get(i), pkg = o.optString("pkg");
                    if (!path.equals("/api/uninstall")) send(path, pkg);
                    else new AlertDialog.Builder(a).setTitle("إلغاء تثبيت " + o.optString("label"))
                            .setMessage("ستُحذف بيانات التطبيق أيضاً من الجهاز.")
                            .setPositiveButton("إلغاء التثبيت", (x, w) -> send(path, pkg))
                            .setNegativeButton("تراجع", null).show();
                }).show();
    }

    private void send(String path, String pkg) {
        request(k -> k.post(path, new JSONObject().put("pkg", pkg)), j -> {
            a.toast(j.optBoolean("ok") ? "أُرسل الأمر إلى الجهاز" : j.optString("msg", "رفض الجهاز الأمر"));
            if (path.equals("/api/uninstall")) a.content.postDelayed(() -> { if (a.tab == 3) load(); }, 3500);
        });
    }
}
