package org.verasend;

import android.app.AlertDialog;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.URLEncoder;
import java.util.*;

/** Files stored on the veraDroid device, through the admin page API. */
class DeviceFiles {
    private final MainActivity a;
    private final Remote remote;
    private String root = "sdcard", path = "";
    private boolean readonly;
    private int generation;
    private JSONObject clip; // source root/path/names plus the copy flag

    DeviceFiles(MainActivity activity, Remote r) { a = activity; remote = r; }

    boolean back() {
        if (path.isEmpty()) return false;
        int cut = path.lastIndexOf('/');
        path = cut < 0 ? "" : path.substring(0, cut);
        remote.show();
        return true;
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
        catch (UnsupportedEncodingException e) { throw new IllegalStateException(e); }
    }

    private String full(String name) { return path.isEmpty() ? name : path + "/" + name; }

    void show(LinearLayout into) {
        LinearLayout tools = new LinearLayout(a);
        tools.addView(a.button("تخزين Android", v -> open("sdcard", "")), new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(a.button("مكتبة Kindle", v -> open("kindle", "")), new LinearLayout.LayoutParams(0, -2, 1));
        into.addView(tools);
        LinearLayout more = new LinearLayout(a);
        more.addView(a.button("➕ مجلد", v -> ask("اسم المجلد", "", n -> post("mkdir", body("name", n)))),
                new LinearLayout.LayoutParams(0, -2, 1));
        more.addView(a.button("🔄 تحديث", v -> remote.show()), new LinearLayout.LayoutParams(0, -2, 1));
        if (clip != null) more.addView(a.button(clip.optBoolean("copy") ? "📥 لصق النسخة" : "📥 نقل إلى هنا", v -> {
            try { clip.put("toRoot", root).put("toPath", path); }
            catch (JSONException e) { return; }
            JSONObject data = clip;
            clip = null;
            a.toast("جارٍ التنفيذ…");
            post("move", data);
        }), new LinearLayout.LayoutParams(0, -2, 1));
        if (clip != null) more.addView(a.button("✖️ إلغاء", v -> { clip = null; remote.show(); }));
        into.addView(more);
        TextView status = a.text("جارٍ قراءة ملفات الجهاز…", 13, Color.GRAY);
        into.addView(status);
        ScrollView scroll = new ScrollView(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box);
        into.addView(scroll);
        remote.count = status;
        int g = ++generation;
        String url = "/api/fs/list?root=" + root + "&path=" + enc(path);
        remote.request(k -> k.get(url), j -> {
            if (g != generation) return;
            JSONArray items = j.optJSONArray("items");
            if (items == null) { status.setText("❌ " + j.optString("msg", "تعذر الفتح")); return; }
            readonly = !j.isNull("readonly") && !j.optString("readonly").isEmpty() && !"false".equals(j.optString("readonly"));
            status.setText("/" + path + "  •  " + items.length() + " عنصر" + (readonly ? "  •  للقراءة فقط" : ""));
            List<JSONObject> list = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) list.add(items.optJSONObject(i));
            list.sort((x, y) -> x.optBoolean("dir") != y.optBoolean("dir") ? (x.optBoolean("dir") ? -1 : 1)
                    : x.optString("name").compareToIgnoreCase(y.optString("name")));
            for (JSONObject o : list) box.addView(row(o));
        });
    }

    private void open(String r, String p) { root = r; path = p; remote.show(); }

    private View row(JSONObject o) {
        String name = o.optString("name");
        boolean dir = o.optBoolean("dir");
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(6));
        row.setBackground(a.round(a.surface(), 14));
        ImageView icon = new ImageView(a);
        if (dir) icon.setImageResource(R.drawable.folder);
        else icon.setImageDrawable(new FileIcon(name));
        row.addView(icon, new LinearLayout.LayoutParams(a.dp(42), a.dp(42)));
        String info = dir ? "مجلد" : android.text.format.Formatter.formatFileSize(a, o.optLong("size"));
        row.addView(a.text(name + "\n" + info, 14, a.ink()), new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(v -> { if (dir) open(root, full(name)); else menu(o); });
        row.setOnLongClickListener(v -> { menu(o); return true; });
        LinearLayout outer = new LinearLayout(a);
        outer.setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3));
        outer.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return outer;
    }

    private void menu(JSONObject o) {
        String name = o.optString("name");
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (!o.optBoolean("dir")) {
            labels.add("⬇️ تنزيل إلى الهاتف"); actions.add(() -> download(name));
            labels.add("👁 عرض كنص"); actions.add(() -> preview(name));
        }
        labels.add("📋 نسخ");
        actions.add(() -> hold(name, true));
        if (!readonly && !o.optBoolean("locked")) {
            labels.add("✂️ نقل");
            actions.add(() -> hold(name, false));
            labels.add("✏️ إعادة تسمية");
            actions.add(() -> ask("اسم جديد", name, n -> post("rename", body("name", name, "to", n))));
            labels.add("🗑️ حذف");
            actions.add(() -> new AlertDialog.Builder(a).setTitle("حذف من الجهاز")
                    .setMessage("سيُحذف «" + name + "» نهائياً.")
                    .setPositiveButton("حذف", (d, w) -> post("delete", body("names", new JSONArray().put(name))))
                    .setNegativeButton("إلغاء", null).show());
        }
        new AlertDialog.Builder(a).setTitle(name)
                .setItems(labels.toArray(new String[0]), (d, i) -> actions.get(i).run()).show();
    }

    private void preview(String name) {
        String url = "/api/fs/text?root=" + root + "&path=" + enc(full(name));
        remote.request(k -> k.get(url), j -> {
            TextView text = a.text(j.optBoolean("ok") ? j.optString("text") : j.optString("msg", "تعذر الفتح"), 12, a.ink());
            text.setTextIsSelectable(true);
            ScrollView scroll = new ScrollView(a);
            scroll.addView(text);
            new AlertDialog.Builder(a).setTitle(name).setView(scroll).setPositiveButton("إغلاق", null).show();
        });
    }

    private void hold(String name, boolean copy) {
        clip = body("names", new JSONArray().put(name), "copy", copy);
        a.toast("افتح المجلد المطلوب ثم اضغط اللصق");
        remote.show();
    }

    private JSONObject body(Object... pairs) {
        JSONObject o = new JSONObject();
        try {
            o.put("root", root).put("path", path);
            for (int i = 0; i < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException e) { throw new IllegalStateException(e); }
        return o;
    }

    private void post(String operation, JSONObject data) {
        remote.request(k -> k.post("/api/fs/" + operation, data), j -> {
            a.toast(j.optBoolean("ok") ? "✅ تم" : "❌ " + j.optString("msg", "فشلت العملية"));
            if (a.tab == 3) remote.show();
        });
    }

    /** Saves to the phone's Download folder without replacing existing files. */
    private void download(String name) {
        File folder = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
        String url = "/api/fs/get?root=" + root + "&path=" + enc(full(name));
        a.toast("جارٍ التنزيل…");
        remote.request(k -> {
            File target = new File(folder, name);
            for (int i = 2; target.exists(); i++) target = new File(folder, i + "_" + name);
            k.download(url, target);
            return new JSONObject().put("file", target.getName());
        }, j -> a.toast("✅ حُفظ في Download: " + j.optString("file")));
    }

    private interface Text { void got(String s); }
    private void ask(String title, String value, Text then) {
        EditText e = new EditText(a);
        e.setText(value);
        new AlertDialog.Builder(a).setTitle(title).setView(e).setNegativeButton("إلغاء", null)
                .setPositiveButton("موافق", (d, w) -> {
                    String s = e.getText().toString().trim();
                    if (s.isEmpty() || s.equals(".") || s.equals("..") || s.contains("/")) a.toast("اسم غير صالح");
                    else then.got(s);
                }).show();
    }
}
