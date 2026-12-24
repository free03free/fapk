package org.verasend;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.zip.*;

public class MainActivity extends Activity {
    private static final int ACCENT = 0xFF0F766E;
    private static class Item {
        File file; String name, detail, fileName, badge = "", to = "books"; Drawable icon; long size; boolean dir, ok, system;
    }

    private SharedPreferences prefs;
    private boolean dark;
    private int tab, generation;
    private int everything; // 0 folders, 1 all APKs, 2 all books
    private static final String BOOKS = ".*\\.(epub|pdf|mobi|azw|azw3|kfx|txt|fb2|djvu|cbz|cbr)";
    private File folder = Environment.getExternalStorageDirectory();
    private LinearLayout content, panel;
    private TextView status;
    private ProgressBar bar;
    private Button cancel;
    private Kindle sending;
    private List<Item> installed;
    private final List<Button> tabs = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        prefs = getPreferences(0);
        dark = prefs.getBoolean("dark", false);
        setTheme(dark ? android.R.style.Theme_DeviceDefault_NoActionBar : android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        super.onCreate(b);
        if (b != null) tab = b.getInt("tab");
        getWindow().setStatusBarColor(ACCENT);
        LinearLayout root = column();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(dark ? 0xFF111418 : 0xFFF1F4F5);
        root.setFitsSystemWindows(true);
        TextView title = text("VeraSend", 17, Color.WHITE);
        title.setBackgroundColor(ACCENT);
        title.setPadding(dp(16), dp(8), dp(16), dp(8));
        root.addView(title);
        content = column();
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        panel = column();
        status = text("", 14, ink());
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        cancel = button("إلغاء الإرسال", v -> { if (sending != null) sending.cancel(); });
        panel.addView(status); panel.addView(bar); panel.addView(cancel);
        panel.setPadding(dp(16), dp(8), dp(16), dp(8));
        panel.setVisibility(View.GONE);
        root.addView(panel);
        LinearLayout nav = new LinearLayout(this);
        String[] names = {"📱 التطبيقات", "📁 الملفات", "⚙️ الإعدادات"};
        for (int i = 0; i < 3; i++) {
            int n = i;
            Button t = button(names[i], v -> show(n));
            t.setBackgroundColor(Color.TRANSPARENT);
            tabs.add(t);
            nav.addView(t, new LinearLayout.LayoutParams(0, dp(56), 1));
        }
        root.addView(nav);
        setContentView(root);
        show(tab);
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab", tab); }

    @Override protected void onResume() { super.onResume(); if (tab == 1) show(1); }

    @Override public void onBackPressed() {
        if (tab == 1 && everything != 0) { everything = 0; show(1); }
        else if (tab == 1 && !folder.equals(Environment.getExternalStorageDirectory())) { folder = folder.getParentFile(); show(1); }
        else super.onBackPressed();
    }

    private void show(int n) {
        tab = n;
        generation++;
        content.removeAllViews();
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).setTextColor(i == n ? (dark ? 0xFF5EEAD4 : ACCENT) : Color.GRAY);
        if (n == 0) appsPage(); else if (n == 1) filesPage(); else settingsPage();
    }

    // ---------- pages ----------
    private void appsPage() {
        if (installed != null) { listPage(installed, true); return; }
        content.addView(text("جارٍ فحص التطبيقات…", 16, ink()));
        int g = generation;
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<Item> found = new ArrayList<>();
            for (PackageInfo p : pm.getInstalledPackages(PackageManager.GET_META_DATA)) {
                if (p.packageName.equals(getPackageName())) continue;
                Item i = parse(p, new File(p.applicationInfo.sourceDir));
                i.fileName = p.packageName + ".apk";
                found.add(i);
            }
            runOnUiThread(() -> { installed = found; if (g == generation) show(0); });
        }).start();
    }

    private void filesPage() {
        boolean allowed = Build.VERSION.SDK_INT >= 30 ? Environment.isExternalStorageManager()
                : checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        if (!allowed) {
            content.addView(text("يحتاج متصفح الملفات إلى إذن الوصول إلى التخزين.", 16, ink()));
            content.addView(button("منح الإذن", v -> {
                if (Build.VERSION.SDK_INT >= 30) startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                else requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
            }));
            return;
        }
        content.addView(text(everything != 0 ? "جارٍ البحث في كل الذاكرة…" : "جارٍ قراءة المجلد…", 16, ink()));
        int g = generation;
        File dir = everything != 0 ? Environment.getExternalStorageDirectory() : folder;
        int mode = everything;
        boolean deep = mode != 0;
        new Thread(() -> {
            List<Item> found = new ArrayList<>();
            List<File> children = new ArrayList<>();
            collect(dir, deep, children);
            for (File f : children) {
                boolean apk = f.getName().toLowerCase(Locale.ROOT).endsWith(".apk");
                String lower = f.getName().toLowerCase(Locale.ROOT);
                if (mode == 1 && !apk || mode == 2 && !lower.matches(BOOKS)) continue;
                PackageInfo p = apk && f.isFile() ? getPackageManager().getPackageArchiveInfo(f.getPath(), PackageManager.GET_META_DATA) : null;
                Item i;
                if (p != null) {
                    p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = f.getPath();
                    i = parse(p, f);
                } else {
                    i = new Item();
                    i.file = f; i.name = f.getName(); i.dir = f.isDirectory();
                    i.size = f.length();
                    i.ok = !apk;
                    i.detail = i.dir ? "مجلد" : apk ? "ملف APK تالف أو غير مقروء"
                            : (lower.matches(BOOKS) ? "📚 كتاب" : "📄 ملف") + "  •  " + android.text.format.Formatter.formatFileSize(this, i.size);
                }
                i.fileName = f.getName();
                if (deep) i.detail += "\n📂 " + f.getParent();
                found.add(i);
            }
            runOnUiThread(() -> { if (g == generation) { content.removeAllViews(); listPage(found, false); } });
        }).start();
    }

    private void collect(File dir, boolean deep, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isHidden() && !prefs.getBoolean("hidden", true)) continue;
            if (deep && f.isDirectory()) collect(f, true, out);
            else out.add(f);
        }
    }

    private void settingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = column();
        box.setPadding(dp(16), dp(8), dp(16), dp(16));
        scroll.addView(box);
        content.addView(scroll);
        box.addView(option("▶️ خدمة الإرسال (تشغيل/إيقاف)", "service", true));
        box.addView(text("الاتصال", 18, ink()));
        box.addView(input("العنوان، مثل 192.168.1.5:8080", "address", InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_CLASS_TEXT));
        box.addView(input("رمز PIN", "pin", InputType.TYPE_CLASS_NUMBER));
        box.addView(button("اختبار الاتصال", v -> connect(null)));
        box.addView(text("العرض", 18, ink()));
        box.addView(option("الوضع الداكن", "dark", false));
        box.addView(option("إظهار الملفات المخفية", "hidden", true));
        box.addView(option("إظهار تطبيقات النظام", "system", false));
        box.addView(option("إظهار غير المتوافقة", "bad", false));
        box.addView(option("ترتيب حسب الحجم", "bySize", false));
        box.addView(text("الإرسال", 18, ink()));
        box.addView(option("تأكيد قبل الإرسال", "confirm", true));
        box.addView(option("إبقاء الشاشة مضاءة أثناء الإرسال", "awake", true));
    }

    private void listPage(List<Item> source, boolean apps) {
        List<Item> rows = new ArrayList<>();
        BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int pos, View old, ViewGroup parent) { return card(rows.get(pos)); }
        };
        EditText search = new EditText(this);
        search.setHint("🔍 بحث");
        search.setSingleLine();
        TextView count = text(apps || everything != 0 ? "" : folder.getPath(), 13, Color.GRAY);
        Runnable filter = () -> {
            String q = search.getText().toString().toLowerCase(Locale.ROOT);
            rows.clear();
            for (Item i : source) {
                if (apps && i.system && !prefs.getBoolean("system", false)) continue;
                if (!i.dir && !i.ok && !prefs.getBoolean("bad", false) && apps) continue;
                if (i.name.toLowerCase(Locale.ROOT).contains(q)) rows.add(i);
            }
            Comparator<Item> order = (x, y) -> x.name.compareToIgnoreCase(y.name);
            if (prefs.getBoolean("bySize", false)) order = (x, y) -> Long.compare(y.size, x.size);
            Comparator<Item> then = order;
            rows.sort((x, y) -> x.dir != y.dir ? (x.dir ? -1 : 1) : then.compare(x, y));
            if (apps || everything != 0) count.setText(rows.size() + (apps ? " تطبيق" : " ملف"));
            adapter.notifyDataSetChanged();
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable e) { filter.run(); }
        });
        content.addView(search);
        content.addView(count);
        if (!apps) {
            LinearLayout modes = new LinearLayout(this);
            String[] labels = {"📁 المجلدات", "📦 كل APK", "📚 كل الكتب"};
            for (int m = 0; m < 3; m++) {
                int mode = m;
                Button t = button(labels[m], v -> { everything = mode; show(1); });
                t.setEnabled(everything != m);
                modes.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            }
            content.addView(modes);
        }
        if (!apps && everything == 0 && !folder.equals(Environment.getExternalStorageDirectory()))
            content.addView(button("⬆️ المجلد السابق", v -> onBackPressed()));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            Item i = rows.get(pos);
            if (i.dir) { folder = i.file; show(1); }
            else details(i);
        });
        content.addView(list);
        filter.run();
    }

    // ---------- apps ----------
    private Item parse(PackageInfo p, File file) {
        PackageManager pm = getPackageManager();
        ApplicationInfo a = p.applicationInfo;
        Item i = new Item();
        i.file = file;
        i.size = file.length();
        i.name = a.loadLabel(pm).toString();
        i.icon = a.loadIcon(pm);
        i.system = (a.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        boolean arm = true;
        try (ZipFile z = new ZipFile(file)) {
            boolean libs = false, found = false;
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements();) {
                String n = e.nextElement().getName();
                if (n.startsWith("lib/")) libs = true;
                if (n.startsWith("lib/armeabi")) found = true;
            }
            arm = !libs || found;
        } catch (java.io.IOException e) { arm = false; }
        String problem = a.minSdkVersion > 25 ? "يتطلب Android أحدث من 7.1" : a.splitSourceDirs != null ? "تطبيق مقسم" : !arm ? "لا يدعم ARM 32-bit" : null;
        i.ok = problem == null;
        i.badge = !i.ok ? "❌ " + problem : a.metaData != null && a.metaData.containsKey("com.google.android.gms.version")
                ? "⚠️ يستخدم خدمات Google" : "✅ مرشح للعمل";
        i.detail = "الإصدار " + p.versionName + "  •  " + android.text.format.Formatter.formatFileSize(this, i.size)
                + "\nAPI " + a.minSdkVersion + "  •  " + p.packageName;
        return i;
    }

    private void details(Item i) {
        if (!i.fileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
            new AlertDialog.Builder(this).setTitle(i.name)
                    .setMessage(i.detail + "\n\nأين تريد حفظه؟ (مكتبة Kindle لا تقرأ كل الصيغ)")
                    .setPositiveButton("Books في Android", (x, w) -> { i.to = "books"; connect(i); })
                    .setNegativeButton("مكتبة Kindle", (x, w) -> { i.to = "kindle"; connect(i); })
                    .setNeutralButton("إلغاء", null).show();
            return;
        }
        if (!prefs.getBoolean("confirm", true) && i.ok) { connect(i); return; }
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(i.name).setIcon(i.icon)
                .setMessage(i.badge + "\n" + i.detail).setNegativeButton("إلغاء", null);
        if (i.ok) d.setPositiveButton("إرسال وتثبيت", (x, w) -> connect(i));
        d.show();
    }

    /** item == null: connection test only. */
    private void connect(Item item) {
        if (!prefs.getBoolean("service", true)) { toast("خدمة الإرسال متوقفة، شغّلها من الإعدادات"); return; }
        if (sending != null) { toast("انتظر انتهاء العملية الحالية"); return; }
        String address = prefs.getString("address", ""), pin = prefs.getString("pin", "");
        if (address.isEmpty() || pin.isEmpty()) { toast("أدخل العنوان ورمز PIN أولاً"); show(2); return; }
        Kindle k = sending = new Kindle(address);
        panel.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        cancel.setVisibility(item == null ? View.GONE : View.VISIBLE);
        status.setText(item == null ? "جارٍ الاتصال…" : "جارٍ إرسال " + item.name);
        if (prefs.getBoolean("awake", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String result;
            try {
                k.login(pin);
                if (item != null) k.upload(item.file, item.fileName, item.to, p -> runOnUiThread(() -> bar.setProgress(p)));
                result = item == null ? "✅ الاتصال ناجح" : "✅ وصل " + item.name + (item.fileName.toLowerCase(Locale.ROOT).endsWith(".apk") ? "، تابع التثبيت على الجهاز" : " إلى الجهاز");
            } catch (Exception e) {
                result = k.cancelled ? "أُلغي الإرسال" : "❌ فشل: " + e.getMessage();
            }
            String done = result;
            runOnUiThread(() -> {
                sending = null;
                status.setText(done);
                cancel.setVisibility(View.GONE);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }).start();
    }

    // ---------- widgets ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    private int ink() { return dark ? 0xFFF1F5F9 : 0xFF1E293B; }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setPadding(dp(8), dp(8), dp(8), dp(8));
        return t;
    }
    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setOnClickListener(l);
        return b;
    }
    private EditText input(String hint, String key, int type) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setInputType(type); e.setText(prefs.getString(key, ""));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable v) { prefs.edit().putString(key, v.toString().trim()).apply(); }
        });
        return e;
    }
    private Switch option(String label, String key, boolean fallback) {
        Switch s = new Switch(this);
        s.setText(label); s.setPadding(dp(8), dp(12), dp(8), dp(12));
        s.setChecked(prefs.getBoolean(key, fallback));
        s.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean(key, on).apply();
            if (key.equals("service") && !on && sending != null) sending.cancel();
            if (key.equals("dark") && sending == null) recreate();
        });
        return s;
    }
    private View card(Item i) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        ImageView image = new ImageView(this);
        if (i.icon != null) image.setImageDrawable(i.icon);
        else image.setImageResource(i.dir ? android.R.drawable.ic_menu_agenda : android.R.drawable.ic_menu_help);
        row.addView(image, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout info = column();
        info.addView(text(i.name, 16, ink()));
        info.addView(text(i.detail + (i.badge.isEmpty() ? "" : "\n" + i.badge), 12, Color.GRAY));
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(dark ? 0xFF1C2128 : Color.WHITE);
        shape.setCornerRadius(dp(14));
        row.setBackground(shape);
        LinearLayout outer = column();
        outer.setPadding(dp(10), dp(5), dp(10), dp(5));
        outer.addView(row);
        return outer;
    }
}
