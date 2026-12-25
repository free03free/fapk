package org.verasend;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

/** File manager tab. */
class Browser {
    private static final String BOOKS = ".*\\.(epub|pdf|mobi|azw|azw3|kfx|txt|fb2|djvu|cbz|cbr)";
    private static final String IMAGES = ".*\\.(jpg|jpeg|png|gif|webp|bmp)";
    private static final String TEXTS = ".*\\.(txt|md|json|xml|log|csv|ini|conf|yml|yaml|html|htm|css|js|sh|opf|ncx|java|py|fb2|srt)";
    private static final String ARCHIVES = ".*\\.(zip|apk|epub|cbz|jar|docx|xlsx|pptx|apks|xapk)";

    private final MainActivity a;
    private final File home = Environment.getExternalStorageDirectory();
    private File dir = home;
    private int mode, generation; // 0 = folders, otherwise a CATS index
    private static final String[] CATS = {"المجلدات", "التطبيقات", "الكتب", "الصور", "الصوت", "الفيديو", "المستندات", "المضغوطة"};
    private static final String[] CAT_RULES = {"", ".*\\.(apk|apks|xapk)", BOOKS, IMAGES, ".*\\.(mp3|m4a|wav|ogg|flac|aac|opus|amr)",
            ".*\\.(mp4|mkv|webm|avi|mov|3gp)", ".*\\.(pdf|doc|docx|xls|xlsx|ppt|pptx|txt|odt|csv|rtf)", ".*\\.(zip|rar|7z|tar|gz|jar)"};
    private static final String[] SORTS = {"الاسم", "الحجم", "تاريخ التعديل", "النوع"};
    private String query = "";
    private boolean selecting, cutting, working;
    private final Set<File> selected = new LinkedHashSet<>();
    private final List<File> clipboard = new ArrayList<>(), loaded = new ArrayList<>(), rows = new ArrayList<>();
    private final Map<String, Bitmap> thumbs = new ConcurrentHashMap<>();
    private final Map<String, String> verdicts = new ConcurrentHashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private BaseAdapter adapter;
    private TextView count;
    private LinearLayout bottom;

    Browser(MainActivity activity) { a = activity; }

    boolean back() {
        if (selecting) { selecting = false; selected.clear(); }
        else if (mode != 0) mode = 0;
        else if (!roots().contains(dir)) dir = dir.getParentFile();
        else return false;
        show();
        return true;
    }

    private List<File> roots() {
        List<File> out = new ArrayList<>();
        out.add(home);
        for (File f : a.getExternalFilesDirs(null)) {
            if (f == null) continue;
            int cut = f.getPath().indexOf("/Android/");
            File r = cut > 0 ? new File(f.getPath().substring(0, cut)) : null;
            if (r != null && !out.contains(r)) out.add(r);
        }
        return out;
    }

    void show() {
        a.content.removeAllViews();
        boolean allowed = Build.VERSION.SDK_INT >= 30 ? Environment.isExternalStorageManager()
                : a.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        if (!allowed) {
            a.content.addView(a.text("يحتاج متصفح الملفات إلى إذن الوصول إلى التخزين.", 16, a.ink()));
            a.content.addView(a.button("منح الإذن", v -> {
                if (Build.VERSION.SDK_INT >= 30) a.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + a.getPackageName())));
                else a.requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            }));
            return;
        }
        LinearLayout top = bar();
        for (File r : roots()) top.addView(a.button(r.equals(home) ? "📱 الهاتف" : "💾 " + r.getName(), v -> open(r)));
                a.content.addView(scroll(top));
        LinearLayout tools = bar();
        tools.addView(a.button("🗂 تصفية: " + (mode == 0 ? "الكل" : CATS[mode]), v ->
                new AlertDialog.Builder(a).setTitle("عرض حسب النوع").setItems(CATS, (x, w) -> {
                    mode = w; selecting = false; selected.clear(); show();
                }).show()), new LinearLayout.LayoutParams(0, -2, 1));
        int sort = a.prefs.getInt("sort", 0);
        boolean reverse = a.prefs.getBoolean("reverse", false);
        tools.addView(a.button("⇅ " + SORTS[sort] + (reverse ? " (معكوس)" : ""), v -> {
            String[] options = {SORTS[0], SORTS[1], SORTS[2], SORTS[3], "عكس الترتيب"};
            new AlertDialog.Builder(a).setTitle("ترتيب حسب").setItems(options, (x, w) -> {
                if (w == 4) a.prefs.edit().putBoolean("reverse", !reverse).apply();
                else a.prefs.edit().putInt("sort", w).apply();
                show();
            }).show();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        a.content.addView(tools);
        if (mode == 0 && !roots().contains(dir)) {
            LinearLayout crumbs = bar();
            List<File> path = new ArrayList<>();
            for (File f = dir; f != null; f = f.getParentFile()) {
                path.add(0, f);
                if (roots().contains(f)) break;
            }
            for (File f : path.subList(1, path.size())) crumbs.addView(a.button(f.getName() + " ‹", v -> open(f)));
            a.content.addView(scroll(crumbs));
        }
        EditText search = new EditText(a);
        search.setHint("🔍 بحث");
        search.setSingleLine();
        a.style(search);
        search.setText(query);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            public void onTextChanged(CharSequence s, int x, int y, int z) {}
            public void afterTextChanged(Editable e) { query = e.toString(); filter(); }
        });
        a.content.addView(search);
        count = a.text("جارٍ القراءة…", 12, Color.GRAY);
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
        list.setOnItemClickListener((p, v, i, id) -> {
            File f = rows.get(i);
            if (selecting) toggle(f);
            else if (f.isDirectory()) open(f);
            else preview(f);
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            selecting = true;
            toggle(rows.get(i));
            return true;
        });
        a.content.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        bottom = bar();
        a.content.addView(scroll(bottom));
        actions();
        load();
    }

    private LinearLayout bar() { return new LinearLayout(a); }
    private View scroll(View v) { HorizontalScrollView s = new HorizontalScrollView(a); s.addView(v); return s; }
    private void open(File f) { dir = f; mode = 0; query = ""; selecting = false; selected.clear(); show(); }

    private void load() {
        int g = ++generation, m = mode;
        File from = m == 0 ? dir : home;
        boolean hidden = a.prefs.getBoolean("hidden", true);
        loaded.clear();
        rows.clear();
        new Thread(() -> {
            List<File> out = new ArrayList<>();
            boolean readable = from.listFiles() != null;
            collect(from, m, hidden, out);
            a.runOnUiThread(() -> {
                if (g != generation) return;
                loaded.clear();
                loaded.addAll(out);
                filter();
                if (!readable) count.setText("يمنع Android قراءة هذا المجلد");
            });
        }).start();
    }

    private void collect(File from, int m, boolean hidden, List<File> out) {
        File[] files = from.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isHidden() && !hidden) continue;
            if (m == 0) out.add(f);
            else if (f.isDirectory()) collect(f, m, hidden, out);
            else if (lower(f).matches(CAT_RULES[m])) out.add(f);
        }
    }

    private void filter() {
        rows.clear();
        for (File f : loaded) if (lower(f).contains(query.toLowerCase(Locale.ROOT))) rows.add(f);
        Comparator<File> by = (x, y) -> x.getName().compareToIgnoreCase(y.getName());
        int sort = a.prefs.getInt("sort", 0);
        if (sort == 1) by = (x, y) -> Long.compare(y.length(), x.length());
        if (sort == 2) by = (x, y) -> Long.compare(y.lastModified(), x.lastModified());
        if (sort == 3) by = Comparator.<File, String>comparing(f -> lower(f).substring(lower(f).lastIndexOf('.') + 1))
                .thenComparing(Browser::lower);
        if (a.prefs.getBoolean("reverse", false)) by = by.reversed();
        Comparator<File> then = by;
        rows.sort((x, y) -> x.isDirectory() != y.isDirectory() ? (x.isDirectory() ? -1 : 1) : then.compare(x, y));
        int folders = 0;
        for (File f : rows) if (f.isDirectory()) folders++;
        count.setText("📁 المجلدات: " + folders + "  •  📄 الملفات: " + (rows.size() - folders) + (selecting ? "  •  المحدد: " + selected.size() : ""));
        adapter.notifyDataSetChanged();
    }

    private static String lower(File f) { return f.getName().toLowerCase(Locale.ROOT); }

    private String details(File f) {
        String date = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()));
        if (!f.isDirectory()) return android.text.format.Formatter.formatFileSize(a, f.length()) + "  •  " + date;
        String[] inside = f.list();
        return (inside == null ? "مجلد" : inside.length + " عنصر") + "  •  " + date;
    }

    private View row(File f) {
        LinearLayout row = bar();
        row.setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(6));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(a.round(selected.contains(f) ? 0x440F766E : a.surface(), 14));
        String n = lower(f);
        Bitmap thumb = thumbs.get(f.getPath());
        if (thumb != null) {
            ImageView image = new ImageView(a);
            image.setImageBitmap(thumb);
            row.addView(image, new LinearLayout.LayoutParams(a.dp(44), a.dp(44)));
        } else {
            row.addView(badge(f), new LinearLayout.LayoutParams(a.dp(44), a.dp(44)));
            if (f.isFile() && n.matches(IMAGES)) worker.execute(() -> {
                if (thumbs.containsKey(f.getPath())) return;
                Bitmap image = decode(f, a.dp(44));
                if (image == null) return;
                thumbs.put(f.getPath(), image);
                a.runOnUiThread(() -> adapter.notifyDataSetChanged());
            });
        }
        boolean apk = f.isFile() && n.endsWith(".apk");
        String verdict = verdicts.get(f.getPath());
        if (apk && verdict == null) worker.execute(() -> inspect(f));
        row.addView(a.text(f.getName() + "\n" + details(f) + (apk ? "\n" + (verdict == null ? "⏳ جارٍ فحص التوافق…" : verdict) : "") + (mode == 0 ? "" : "\n" + f.getParent()), 14, a.ink()),
                new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout outer = new LinearLayout(a);
        outer.setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3));
        outer.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return outer;
    }

    private View badge(File f) {
        ImageView v = new ImageView(a);
        if (f.isDirectory()) v.setImageResource(R.drawable.folder);
        else v.setImageDrawable(new FileIcon(f.getName()));
        return v;
    }

    /** Reads the APK once: its own icon and whether it suits veraDroid. */
    private void inspect(File f) {
        if (verdicts.containsKey(f.getPath())) return;
        String verdict = "❌ ملف تالف أو غير مقروء";
        try {
            PackageInfo p = a.getPackageManager().getPackageArchiveInfo(f.getPath(), PackageManager.GET_META_DATA);
            if (p != null) {
                p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = f.getPath();
                MainActivity.Item item = a.parse(p, f);
                verdict = item.badge;
                int size = a.dp(44);
                Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                item.icon.setBounds(0, 0, size, size);
                item.icon.draw(new Canvas(b));
                thumbs.put(f.getPath(), b);
            }
        } catch (RuntimeException ignored) {}
        verdicts.put(f.getPath(), verdict);
        a.runOnUiThread(() -> adapter.notifyDataSetChanged());
    }

    private static Bitmap decode(File f, int size) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > size * 2) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    // ---------- contents ----------
    private void preview(File f) {
        String n = lower(f);
        if (n.endsWith(".apk")) {
            PackageInfo p = a.getPackageManager().getPackageArchiveInfo(f.getPath(), PackageManager.GET_META_DATA);
            if (p != null) {
                p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = f.getPath();
                MainActivity.Item i = a.parse(p, f);
                i.fileName = f.getName();
                a.details(i);
                return;
            }
        }
        AlertDialog.Builder d = new AlertDialog.Builder(a).setTitle(f.getName())
                .setPositiveButton("إرسال", (x, w) -> a.sendFiles(Collections.singletonList(f)))
                .setNegativeButton("إغلاق", null);
        Bitmap image = n.matches(IMAGES) ? decode(f, a.dp(300)) : null;
        if (image != null) {
            ImageView v = new ImageView(a);
            v.setImageBitmap(image);
            v.setAdjustViewBounds(true);
            d.setView(v);
        } else {
            String body = details(f);
            try {
                if (n.matches(TEXTS)) {
                    try (InputStream in = new FileInputStream(f)) {
                        byte[] b = new byte[20000];
                        int len = 0, r;
                        while (len < b.length && (r = in.read(b, len, b.length - len)) > 0) len += r;
                        body += "\n\n" + new String(b, 0, len, "UTF-8");
                    }
                } else if (n.matches(ARCHIVES)) {
                    try (ZipFile z = new ZipFile(f)) {
                        StringBuilder s = new StringBuilder("\n\nالمحتويات (" + z.size() + "):");
                        Enumeration<? extends ZipEntry> e = z.entries();
                        for (int k = 0; k < 300 && e.hasMoreElements(); k++) s.append('\n').append(e.nextElement().getName());
                        body += s;
                    }
                } else body += "\n\nلا توجد معاينة لهذا النوع.";
            } catch (Exception e) { body += "\n\nتعذرت قراءة المحتوى."; }
            d.setMessage(body);
        }
        d.show();
    }

    // ---------- operations ----------
    private void toggle(File f) {
        if (!selected.remove(f)) selected.add(f);
        filter();
        actions();
    }

    private void actions() {
        bottom.removeAllViews();
        if (selecting) {
            add("📤 إرسال", () -> {
                List<File> files = new ArrayList<>();
                for (File f : selected) if (f.isFile()) files.add(f);
                if (files.isEmpty()) a.toast("حدد ملفات (لا تُرسل المجلدات)");
                else a.sendFiles(files);
            });
            add("📋 نسخ", () -> hold(false));
            add("✂️ نقل", () -> hold(true));
            add("✏️ تسمية", () -> {
                if (selected.size() != 1) { a.toast("حدد عنصراً واحداً"); return; }
                File f = selected.iterator().next();
                ask("اسم جديد", f.getName(), name -> {
                    File to = new File(f.getParentFile(), name);
                    if (to.exists() || !f.renameTo(to)) a.toast("تعذرت إعادة التسمية");
                    else open(dir);
                });
            });
            add("🗑️ حذف", () -> {
                List<File> files = new ArrayList<>(selected);
                if (files.isEmpty()) return;
                new AlertDialog.Builder(a).setTitle("حذف نهائي")
                        .setMessage("سيُحذف " + files.size() + " عنصر مع محتوياته، ولا يمكن التراجع.")
                        .setPositiveButton("حذف", (x, w) -> run(() -> { for (File f : files) delete(f); }))
                        .setNegativeButton("إلغاء", null).show();
            });
            add("✖️ إنهاء", () -> back());
        } else {
            add("➕ مجلد", () -> ask("اسم المجلد", "", name -> {
                if (!new File(dir, name).mkdir()) a.toast("تعذر إنشاء المجلد");
                else open(dir);
            }));
            if (!clipboard.isEmpty() && mode == 0) add("📥 لصق (" + clipboard.size() + ")", () -> {
                File target = dir;
                boolean move = cutting;
                List<File> files = new ArrayList<>(clipboard);
                clipboard.clear();
                run(() -> { for (File f : files) paste(f, target, move); });
            });
            if (!clipboard.isEmpty()) add("✖️ إلغاء اللصق", () -> { clipboard.clear(); actions(); });
        }
    }

    private void add(String label, Runnable r) { bottom.addView(a.button(label, v -> r.run())); }

    private void hold(boolean cut) {
        if (selected.isEmpty()) return;
        clipboard.clear();
        clipboard.addAll(selected);
        cutting = cut;
        a.toast("افتح المجلد المطلوب ثم اضغط لصق");
        mode = 0;
        open(dir);
    }

    private interface Name { void got(String name); }
    private void ask(String title, String value, Name then) {
        EditText e = new EditText(a);
        e.setText(value);
        new AlertDialog.Builder(a).setTitle(title).setView(e).setNegativeButton("إلغاء", null)
                .setPositiveButton("موافق", (x, w) -> {
                    String n = e.getText().toString().trim();
                    if (n.isEmpty() || n.equals(".") || n.equals("..") || n.contains("/")) a.toast("اسم غير صالح");
                    else then.got(n);
                }).show();
    }

    private interface Job { void run() throws IOException; }
    private void run(Job job) {
        if (working) { a.toast("انتظر انتهاء العملية الحالية"); return; }
        working = true;
        a.toast("جارٍ التنفيذ…");
        new Thread(() -> {
            String result = "تم";
            try { job.run(); } catch (IOException e) { result = "فشل: " + e.getMessage(); }
            String done = result;
            a.runOnUiThread(() -> {
                working = false;
                selecting = false;
                selected.clear();
                a.toast(done);
                if (a.tab == 1) show();
            });
        }).start();
    }

    private static void delete(File f) throws IOException {
        File[] inside = f.listFiles();
        if (inside != null) for (File c : inside) delete(c);
        if (!f.delete()) throw new IOException("تعذر حذف " + f.getName());
    }

    /** Never overwrites: an existing name gets a number. */
    private static void paste(File from, File folder, boolean move) throws IOException {
        if ((folder.getCanonicalPath() + "/").startsWith(from.getCanonicalPath() + "/"))
            throw new IOException("لا يمكن اللصق داخل المجلد نفسه");
        if (move && folder.equals(from.getParentFile())) return;
        File to = new File(folder, from.getName());
        for (int i = 2; to.exists(); i++) to = new File(folder, i + "_" + from.getName());
        if (move && from.renameTo(to)) return;
        copy(from, to);
        if (move) delete(from);
    }

    private static void copy(File from, File to) throws IOException {
        if (from.isDirectory()) {
            File[] inside = from.listFiles();
            if (inside == null || !to.mkdir()) throw new IOException("تعذر نسخ " + from.getName());
            for (File c : inside) copy(c, new File(to, c.getName()));
            return;
        }
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0;) out.write(b, 0, n);
        }
    }
}
