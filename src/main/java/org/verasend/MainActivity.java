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
    static class Item {
        File file; String name, detail, fileName, badge = "", to = "books"; Drawable icon; long size; boolean dir, ok, system;
    }

    SharedPreferences prefs;
    private boolean dark;
    int tab;
    private int generation;
    private Browser browser;
    private Remote remote;
    private Panel control;
    private DeviceSettings device;
    LinearLayout content;
    private LinearLayout panel;
    private TextView status;
    private ProgressBar bar;
    private Button cancel, close;
    private Kindle sending;
    private List<Item> installed;
    private final List<Button> tabs = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        prefs = getPreferences(0);
        dark = prefs.getBoolean("dark", false);
        setTheme(dark ? android.R.style.Theme_DeviceDefault_NoActionBar : android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        super.onCreate(b);
        browser = new Browser(this);
        remote = new Remote(this);
        control = new Panel(this);
        device = new DeviceSettings(this, remote);
        if (b != null) tab = b.getInt("tab");
        getWindow().setStatusBarColor(ACCENT);
        getWindow().setNavigationBarColor(Color.BLACK);
        LinearLayout root = column();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(dark ? 0xFF111418 : 0xFFD9E4E2);
        root.setFitsSystemWindows(true);
        TextView title = text("VeraSend", 18, Color.WHITE);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setBackgroundColor(ACCENT);
        title.setPadding(dp(16), dp(8), dp(16), dp(8));
        root.addView(title);
        content = column();
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        panel = column();
        status = text("", 14, ink());
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        cancel = button("إلغاء الإرسال", v -> { if (sending != null) sending.cancel(); });
        close = button("✖ إغلاق الرسالة", v -> panel.setVisibility(View.GONE));
        panel.addView(status); panel.addView(bar); panel.addView(cancel); panel.addView(close);
        panel.setPadding(dp(16), dp(8), dp(16), dp(8));
        panel.setVisibility(View.GONE);
        root.addView(panel);
        LinearLayout nav = new LinearLayout(this);
        String[] names = {"التطبيقات", "الملفات", "الإعدادات", "الجهاز", "التحكم"};
        int[] icons = {R.drawable.nav_apps, R.drawable.nav_files, R.drawable.nav_settings, R.drawable.nav_device, R.drawable.nav_panel};
        nav.setBackgroundColor(ACCENT);
        nav.setElevation(dp(12));
        for (int i = 0; i < 5; i++) {
            int n = i;
            Button t = button(names[i], v -> show(n));
            t.setBackgroundColor(Color.TRANSPARENT);
            t.setStateListAnimator(null);
            t.setTextSize(12);
            t.setCompoundDrawablesWithIntrinsicBounds(0, icons[i], 0, 0);
            t.setPadding(0, dp(8), 0, dp(4));
            tabs.add(t);
            nav.addView(t, new LinearLayout.LayoutParams(0, dp(64), 1));
        }
        nav.removeAllViews();
        String off = prefs.getString("offTabs", "");
        for (int index : order())
            if (index == 2 || off.indexOf('0' + index) < 0) nav.addView(tabs.get(index));
        if (off.indexOf('0' + tab) >= 0 && tab != 2) tab = 2;
        root.addView(nav);
        setContentView(root);
        show(tab);
        if (b == null) receive(getIntent());
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == Panel.PICK) control.picked(result, data);
    }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); receive(intent); }

    /** Files arriving from another app's share menu. */
    private void receive(Intent intent) {
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri one = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (one != null) uris.add(one);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            ArrayList<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) uris.addAll(many);
        }
        if (uris.isEmpty()) return;
        toast("جارٍ تجهيز الملفات…");
        new Thread(() -> {
            File folder = new File(getCacheDir(), "shared-" + System.nanoTime());
            folder.mkdirs();
            List<File> files = new ArrayList<>();
            for (Uri uri : uris) {
                if (!"content".equals(uri.getScheme())) continue;
                String name = "file-" + (files.size() + 1);
                try (android.database.Cursor c = getContentResolver().query(uri,
                        new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst() && c.getString(0) != null) name = new File(c.getString(0)).getName();
                }
                File target = new File(folder, name);
                if (target.exists()) target = new File(folder, files.size() + "_" + name);
                try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                     java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0;) out.write(buf, 0, n);
                    files.add(target);
                } catch (Exception e) { target.delete(); }
            }
            runOnUiThread(() -> {
                if (files.isEmpty()) toast("تعذرت قراءة الملفات المشاركة");
                else sendFiles(files);
            });
        }).start();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab", tab); }

    @Override protected void onResume() { super.onResume(); if (tab == 1) show(1); }

    @Override public void onBackPressed() {
        if (tab == 2 && device.open) { if (!device.back()) show(2); }
        else if (tab == 3 && remote.back()) return;
        else if (tab == 4 && control.back()) return;
        else if (tab != 1 || !browser.back()) super.onBackPressed();
    }

    private void show(int n) {
        tab = n;
        if (sending == null) panel.setVisibility(View.GONE); // old results do not follow to other tabs
        device.open = false;
        generation++;
        content.removeAllViews();
        for (int i = 0; i < tabs.size(); i++) {
            int color = i == n ? Color.WHITE : 0xFF9FD3CB;
            tabs.get(i).setTextColor(color);
            tabs.get(i).setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(color));
        }
        if (n == 0) appsPage(); else if (n == 1) browser.show(); else if (n == 3) remote.show(); else if (n == 4) control.show(content); else settingsPage();
    }

    // ---------- pages ----------
    private void appsPage() {
        if (installed != null) { listPage(installed); return; }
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

    private void settingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = column();
        box.setPadding(dp(16), dp(8), dp(16), dp(16));
        scroll.addView(box);
        content.addView(scroll);
        box.addView(button("🛠 إعدادات جهاز veraDroid", v -> device.show()));
        LinearLayout g = section(box, "الخدمة");
        g.addView(option("خدمة الإرسال", "service", true));
        g = section(box, "الاتصال");
        g.addView(input("العنوان، مثل 192.168.1.5:8080", "address", InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_CLASS_TEXT));
        g.addView(input("رمز PIN", "pin", InputType.TYPE_CLASS_NUMBER));
        g.addView(button("🔎 البحث عن الجهاز تلقائياً", v -> findDevice()));
        g.addView(button("اختبار الاتصال", v -> connect(Collections.emptyList())));
        g = section(box, "العرض");
        g.addView(button("↔️ ترتيب الأقسام", v -> arrangeTabs()));
        g.addView(button("👁 إخفاء وإظهار الأقسام", v -> chooseTabs()));
        g.addView(option("الوضع الداكن", "dark", false));
        g.addView(option("إظهار الملفات المخفية", "hidden", true));
        g.addView(option("إظهار تطبيقات النظام", "system", false));
        g.addView(option("إظهار غير المتوافقة", "bad", false));
        g = section(box, "الإرسال");
        g.addView(option("تأكيد قبل الإرسال", "confirm", true));
        g.addView(option("إبقاء الشاشة مضاءة", "awake", true));
    }

    private static final String[] TAB_NAMES = {"التطبيقات", "الملفات", "الإعدادات", "الجهاز", "التحكم"};

    /** Saved order of the bottom bar; the default if missing or damaged. */
    private List<Integer> order() {
        List<Integer> out = new ArrayList<>();
        for (char c : prefs.getString("order", "01342").toCharArray()) {
            int i = c - '0';
            if (i >= 0 && i < 5 && !out.contains(i)) out.add(i);
        }
        return out.size() == 5 ? out : new ArrayList<>(Arrays.asList(0, 1, 3, 4, 2));
    }

    private void saveOrder(List<Integer> order) {
        StringBuilder text = new StringBuilder();
        for (int i : order) text.append(i);
        prefs.edit().putString("order", text.toString()).apply();
        if (sending == null) recreate();
        else toast("يظهر الترتيب الجديد بعد إعادة فتح التطبيق");
    }

    /** Settings can't be hidden, or there would be no way back. */
    private void chooseTabs() {
        int[] ids = {0, 1, 3, 4};
        String off = prefs.getString("offTabs", "");
        String[] names = new String[ids.length];
        boolean[] shown = new boolean[ids.length];
        for (int i = 0; i < ids.length; i++) {
            names[i] = TAB_NAMES[ids[i]];
            shown[i] = off.indexOf('0' + ids[i]) < 0;
        }
        new AlertDialog.Builder(this).setTitle("الأقسام الظاهرة")
                .setMultiChoiceItems(names, shown, (d, i, on) -> shown[i] = on)
                .setPositiveButton("حفظ", (d, w) -> {
                    StringBuilder hidden = new StringBuilder();
                    for (int i = 0; i < ids.length; i++) if (!shown[i]) hidden.append(ids[i]);
                    prefs.edit().putString("offTabs", hidden.toString()).apply();
                    if (sending == null) recreate();
                    else toast("يظهر التغيير بعد إعادة فتح التطبيق");
                }).setNegativeButton("إلغاء", null).show();
    }

    private void arrangeTabs() {
        List<Integer> current = order();
        String[] names = new String[current.size()];
        for (int i = 0; i < names.length; i++) names[i] = (i + 1) + ". " + TAB_NAMES[current.get(i)];
        new AlertDialog.Builder(this).setTitle("اضغط قسماً لتغيير مكانه").setItems(names, (d, from) -> {
            String[] places = {"1 (الأول)", "2", "3", "4", "5 (الأخير)"};
            new AlertDialog.Builder(this).setTitle("المكان الجديد لـ " + TAB_NAMES[current.get(from)])
                    .setItems(places, (x, to) -> {
                        int moved = current.remove((int) from);
                        current.add(to, moved);
                        saveOrder(current);
                    }).show();
        }).setNeutralButton("الترتيب الأصلي", (d, w) -> saveOrder(Arrays.asList(0, 1, 3, 4, 2)))
                .setNegativeButton("إغلاق", null).show();
    }

    private boolean finding;

    private void findDevice() {
        if (finding) return;
        finding = true;
        toast("جارٍ البحث في الشبكة، قد يستغرق دقيقة…");
        new Thread(() -> {
            List<String> found;
            try { found = Finder.search(8080); }
            catch (Exception e) { found = new ArrayList<>(); }
            List<String> result = found;
            runOnUiThread(() -> {
                finding = false;
                if (isFinishing() || isDestroyed()) return;
                if (result.isEmpty()) { toast("لم يُعثر على الجهاز. تأكد من تشغيل صفحة الإدارة ومن شبكة Wi-Fi"); return; }
                String[] choices = result.toArray(new String[0]);
                new AlertDialog.Builder(this).setTitle("اختر جهازك").setItems(choices, (d, i) -> {
                    prefs.edit().putString("address", choices[i]).apply();
                    if (tab == 2) show(2);
                }).setNegativeButton("إلغاء", null).show();
            });
        }).start();
    }

    LinearLayout section(LinearLayout box, String name) {
        TextView t = text(name, 13, accentText());
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        box.addView(t);
        LinearLayout g = column();
        g.setBackground(round(surface(), 18));
        g.setPadding(dp(10), dp(8), dp(10), dp(8));
        box.addView(g);
        return g;
    }

    int surface() { return dark ? 0xFF1C2128 : Color.WHITE; }
    private int accentText() { return dark ? 0xFF5EEAD4 : ACCENT; }
    GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }
    void style(EditText e) {
        e.setBackground(round(surface(), 24));
        e.setPadding(dp(18), dp(12), dp(18), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(10), dp(8), dp(10), dp(2));
        e.setLayoutParams(lp);
    }

    private void listPage(List<Item> source) {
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
        style(search);
        TextView count = text("", 13, Color.GRAY);
        Runnable filter = () -> {
            String q = search.getText().toString().toLowerCase(Locale.ROOT);
            rows.clear();
            for (Item i : source) {
                if (i.system && !prefs.getBoolean("system", false)) continue;
                if (!i.ok && !prefs.getBoolean("bad", false)) continue;
                if (i.name.toLowerCase(Locale.ROOT).contains(q)) rows.add(i);
            }
            Comparator<Item> order = (x, y) -> x.name.compareToIgnoreCase(y.name);
            int sort = prefs.getInt("appSort", 0);
            if (sort == 1) order = (x, y) -> Long.compare(y.size, x.size);
            if (sort == 2) order = (x, y) -> Long.compare(y.file.lastModified(), x.file.lastModified());
            Comparator<Item> then = order;
            rows.sort(then);
            count.setText(rows.size() + " تطبيق");
            adapter.notifyDataSetChanged();
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable e) { filter.run(); }
        });
        content.addView(search);
        content.addView(count);
        String[] sorts = {"الاسم", "الحجم", "تاريخ التحديث"};
        content.addView(button("⇅ ترتيب: " + sorts[prefs.getInt("appSort", 0)], v ->
                new AlertDialog.Builder(this).setTitle("ترتيب حسب").setItems(sorts, (x, w) -> {
                    prefs.edit().putInt("appSort", w).apply();
                    show(0);
                }).show()));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            Item i = rows.get(pos);
            details(i);
        });
        content.addView(list);
        filter.run();
    }

    // ---------- apps ----------
    Item parse(PackageInfo p, File file) {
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
        i.detail = "الإصدار \u2068" + p.versionName + "\u2069  •  " + android.text.format.Formatter.formatFileSize(this, i.size)
                + "\nAPI " + a.minSdkVersion + "  •  " + p.packageName;
        return i;
    }

    void details(Item i) {
        if (!i.fileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
            new AlertDialog.Builder(this).setTitle(i.name)
                    .setMessage(i.detail + "\n\nأين تريد حفظه؟ (مكتبة Kindle لا تقرأ كل الصيغ)")
                    .setPositiveButton("Books في Android", (x, w) -> { i.to = "books"; connect(Collections.singletonList(i)); })
                    .setNegativeButton("مكتبة Kindle", (x, w) -> { i.to = "kindle"; connect(Collections.singletonList(i)); })
                    .setNeutralButton("إلغاء", null).show();
            return;
        }
        if (!prefs.getBoolean("confirm", true) && i.ok) { connect(Collections.singletonList(i)); return; }
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(i.name).setIcon(i.icon)
                .setMessage(i.badge + "\n" + i.detail).setNegativeButton("إلغاء", null);
        if (i.ok) d.setPositiveButton("إرسال وتثبيت", (x, w) -> connect(Collections.singletonList(i)));
        d.show();
    }

    void sendFiles(List<File> files) {
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("إرسال " + files.size() + " ملف")
                .setMessage("أين تُحفظ الكتب والملفات؟ (ملفات APK تُثبَّت)");
        d.setPositiveButton("Books في Android", (x, w) -> queue(files, "books"));
        d.setNegativeButton("مكتبة Kindle", (x, w) -> queue(files, "kindle"));
        d.setNeutralButton("إلغاء", null).show();
    }

    private void queue(List<File> files, String to) {
        List<Item> items = new ArrayList<>();
        for (File f : files) {
            Item i = new Item();
            i.file = f; i.name = i.fileName = f.getName();
            i.to = i.name.toLowerCase(Locale.ROOT).endsWith(".apk") ? "books" : to;
            items.add(i);
        }
        connect(items);
    }

    /** Empty list: connection test only. */
    private void connect(List<Item> items) {
        if (!prefs.getBoolean("service", true)) { toast("خدمة الإرسال متوقفة، شغّلها من الإعدادات"); return; }
        if (sending != null) { toast("انتظر انتهاء العملية الحالية"); return; }
        String address = prefs.getString("address", ""), pin = prefs.getString("pin", "");
        if (address.isEmpty() || pin.isEmpty()) { toast("أدخل العنوان ورمز PIN أولاً"); show(2); return; }
        Kindle k = sending = new Kindle(address);
        panel.setVisibility(View.VISIBLE);
        close.setVisibility(View.GONE);
        bar.setProgress(0);
        cancel.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        bar.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        status.setText("جارٍ الاتصال…");
        if (prefs.getBoolean("awake", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String result;
            try {
                k.login(pin);
                int n = 0;
                for (Item item : items) {
                    String label = "جارٍ إرسال " + (++n) + "/" + items.size() + ": " + item.name;
                    runOnUiThread(() -> status.setText(label));
                    k.upload(item.file, item.fileName, item.to, p -> runOnUiThread(() -> bar.setProgress(p)));
                }
                result = items.isEmpty() ? "✅ الاتصال ناجح" : "✅ اكتمل إرسال " + items.size() + " ملف";
            } catch (Exception e) {
                result = k.cancelled ? "أُلغي الإرسال" : "❌ فشل: " + e.getMessage();
            }
            String done = result;
            runOnUiThread(() -> {
                sending = null;
                status.setText(done);
                cancel.setVisibility(View.GONE);
                bar.setVisibility(View.GONE);
                close.setVisibility(View.VISIBLE);
                // results leave by themselves; failures stay longer so they can be read
                panel.postDelayed(() -> {
                    if (sending == null && status.getText().toString().equals(done)) panel.setVisibility(View.GONE);
                }, done.startsWith("❌") ? 8000 : 3000);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }).start();
    }

    // ---------- widgets ----------
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    int ink() { return dark ? 0xFFF1F5F9 : 0xFF1E293B; }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setPadding(dp(8), dp(8), dp(8), dp(8));
        return t;
    }
    Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setOnClickListener(l);
        b.setTextColor(accentText());
        b.setStateListAnimator(null);
        b.setMinHeight(dp(44)); b.setMinimumHeight(dp(44));
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(18), dp(8), dp(18), dp(8));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x330F766E),
                new android.graphics.drawable.InsetDrawable(round(dark ? 0xFF23303A : 0xFFDDEFEC, 22), dp(3)), round(Color.WHITE, 22)));
        return b;
    }
    private EditText input(String hint, String key, int type) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setInputType(type); e.setText(prefs.getString(key, ""));
        style(e);
        e.setBackground(round(dark ? 0xFF111418 : 0xFFF1F4F5, 14));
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
        row.setBackground(round(surface(), 18));
        row.setElevation(dp(2));
        LinearLayout outer = column();
        outer.setPadding(dp(10), dp(5), dp(10), dp(5));
        outer.addView(row);
        return outer;
    }
}
