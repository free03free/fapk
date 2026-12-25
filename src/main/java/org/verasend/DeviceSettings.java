package org.verasend;

import android.app.AlertDialog;
import android.graphics.*;
import android.text.InputType;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;

/** The system settings of the veraDroid admin page, grouped in cards. */
class DeviceSettings {
    private final MainActivity a;
    private final Remote remote;
    private LinearLayout box;
    private TextView status;
    boolean open;
    private String page; // null = list of sections
    private JSONObject last;

    /** Returns to the list of sections; false if already there. */
    boolean back() {
        if (page == null || last == null) return false;
        page = null;
        redraw();
        return true;
    }

    private void redraw() {
        while (box.getChildCount() > 2) box.removeViewAt(2);
        build(last);
    }

    DeviceSettings(MainActivity activity, Remote r) { a = activity; remote = r; }

    void show() {
        open = true;
        page = null;
        last = null;
        a.content.removeAllViews();
        ScrollView scroll = new ScrollView(a);
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(14));
        scroll.addView(box);
        a.content.addView(scroll);
        load();
    }

    private String pendingKey, pendingValue;

    private void load() {
        last = null;
        box.removeAllViews();
        box.addView(a.button("🔄 تحديث القيم", v -> load()));
        status = a.text("جارٍ قراءة إعدادات الجهاز…", 13, Color.GRAY);
        box.addView(status);
        remote.count = status;
        TextView current = status;
        remote.request(k -> k.get("/api/sys/settings"), j -> {
            if (current != status) return;
            if (j.optJSONObject("settings") == null) { status.setText("❌ " + j.optString("msg", "رد غير متوقع")); return; }
            status.setText("");
            if (pendingKey != null) {
                boolean done = pendingValue.equals(j.optJSONObject("settings").optString(pendingKey));
                status.setText(done ? "✅ أكد الجهاز التغيير" : "⚠️ لم يطبق الجهاز التغيير بعد، اضغط تحديث القيم");
                a.toast(status.getText().toString());
                pendingKey = null;
            }
            last = j;
            build(j);
        });
    }

    private void build(JSONObject j) {
        JSONObject values = j.optJSONObject("settings"), st = j.optJSONObject("status");
        if (st == null) st = new JSONObject();
        LinearLayout light = null;
        if ("1".equals(st.optString("haslight")) || "1".equals(st.optString("haswarmth"))) light = a.section(box, "الإضاءة");
        if ("1".equals(st.optString("haslight"))) slider(light, "السطوع", "light", st.optInt("light"), st.optInt("lightmax", 24));
        if ("1".equals(st.optString("haswarmth"))) slider(light, "حرارة اللون", "warmth", st.optInt("warmth"), 24);

        String[] titles = {"الشاشة", "اللمس", "القفل والمزامنة", "التشخيص", "الصيانة والمشاركة"};
        String[] rules = {"KFB_.*|TEARLOCK", "TOUCH_LOCK|TL_PANEL|INPUT_NEW", "SAVER_.*|LIVE_COVER|PROGRESS_SYNC",
                "LOG_MODE|CRASH_.*|PACKLOGS", ".*"};
        Set<String> used = new HashSet<>();
        try (InputStream in = a.getAssets().open("device_settings.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0;) out.write(buf, 0, n);
            JSONArray all = new JSONArray(out.toString("UTF-8"));
            for (int g = 0; g < titles.length; g++) {
                LinearLayout card = a.section(box, titles[g]);
                for (int i = 0; i < all.length(); i++) {
                    JSONArray d = all.getJSONArray(i);
                    String key = d.getString(0);
                    if (key.matches(rules[g]) && used.add(key)) option(card, d, values.optString(key));
                }
            }
        } catch (IOException | JSONException e) { status.setText("❌ " + e.getMessage()); }

        LinearLayout updates = a.section(box, "التحديثات");
        toggle(updates, "تحديث VeraDroid تلقائياً", "host", j.optBoolean("hostAutoUpdate", true));
        toggle(updates, "تحديث تطبيقات سطح المكتب تلقائياً", "app", j.optBoolean("appAutoUpdate"));

        LinearLayout tools = a.section(box, "أدوات");
        tools.addView(a.button("📸 لقطة شاشة", v -> screenshot()));
        tools.addView(a.button("✨ تحديث الشاشة كاملة", v -> post("/api/sys/refresh", new JSONObject())));
        tools.addView(a.button("📋 إرسال نص إلى حافظة الجهاز", v -> ask("النص", InputType.TYPE_CLASS_TEXT,
                text -> post("/api/sys/clipboard", json("text", text)))));

        Extras extras = new Extras(a, remote);
        LinearLayout more = a.section(box, "المظهر والبلوتوث والتخزين");
        more.addView(a.button("🖼 الخلفية", v -> { remote.count = status; extras.wallpaper(); }));
        more.addView(a.button("🔵 البلوتوث", v -> { remote.count = status; extras.bluetooth(); }));
        more.addView(a.button("💾 مساحة التخزين", v -> { remote.count = status; extras.storage(); }));

        LinearLayout care = a.section(box, "التحديث والتشخيص");
        care.addView(a.button("⬆️ فحص التحديثات", v -> checkUpdate()));
        care.addView(a.button("🩺 رفع سجل التشخيص", v -> confirm(
                "تُرفع سجلات VeraDroid وحالة النظام إلى خادم VeraDroid على الإنترنت.", () -> uploadDiagnostics())));

        LinearLayout adv = a.section(box, "الاتصال المتقدم");
        adv.addView(a.button("تشغيل SSH", v -> post("/api/ssh/start", new JSONObject())));
        adv.addView(a.button("إيقاف SSH", v -> post("/api/ssh/stop", new JSONObject())));
        adv.addView(a.button("تشغيل ADB اللاسلكي (30 دقيقة)", v -> confirm("يفتح تحكماً كاملاً بالجهاز عبر الشبكة.",
                () -> post("/api/adb/start", json("pin", a.prefs.getString("pin", ""), "min", 30)))));
        adv.addView(a.button("إيقاف ADB", v -> post("/api/adb/stop", new JSONObject())));

        adv.addView(a.button("🔑 مفاتيح SSH", v -> keys("ssh")));
        adv.addView(a.button("🔑 مفاتيح ADB", v -> keys("adb")));

        LinearLayout power = a.section(box, "الطاقة");
        power.addView(a.button("🔁 إعادة تشغيل Android", v -> confirm("سينقطع الاتصال، ثم أعد تشغيل صفحة الإدارة.",
                () -> post("/api/sys/restart", new JSONObject()))));
        power.addView(a.button("↩️ العودة إلى Kindle", v -> confirm("سيتوقف Android وتنقطع الصفحة حتى تفتح VeraDroid.",
                () -> post("/api/sys/exit", new JSONObject()))));
        arrange();
    }

    /** Shows either the list of sections or the chosen section alone. */
    private void arrange() {
        List<android.view.View> views = new ArrayList<>();
        while (box.getChildCount() > 2) { views.add(box.getChildAt(2)); box.removeViewAt(2); }
        if (page != null) box.addView(a.button("→ كل الأقسام", v -> back()));
        for (int i = 0; i + 1 < views.size(); i += 2) {
            String name = ((TextView) views.get(i)).getText().toString();
            LinearLayout card = (LinearLayout) views.get(i + 1);
            if (card.getChildCount() == 0) continue;
            if (page == null) {
                LinearLayout item = new LinearLayout(a);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setBackground(a.round(a.surface(), 16));
                item.addView(tile(name, card.getChildCount() + " عناصر  ‹", () -> { page = name; redraw(); }));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, a.dp(5), 0, a.dp(5));
                box.addView(item, lp);
            } else if (page.equals(name)) {
                box.addView(views.get(i));
                box.addView(card);
            }
        }
    }

    private android.view.View tile(String title, String sub, Runnable action) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8));
        TextView head = a.text(title, 16, a.ink()), foot = a.text(sub, 12, Color.GRAY);
        head.setPadding(0, 0, 0, a.dp(2));
        foot.setPadding(0, 0, 0, 0);
        t.addView(head);
        t.addView(foot);
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private void option(LinearLayout card, JSONArray d, String value) throws JSONException {
        String key = d.getString(0), title = d.getString(1), note = d.optString(2);
        JSONArray options = d.getJSONArray(3);
        String[] labels = new String[options.length()], codes = new String[options.length()];
        int chosen = -1;
        for (int i = 0; i < labels.length; i++) {
            codes[i] = options.getJSONArray(i).getString(0);
            labels[i] = options.getJSONArray(i).getString(1);
            if (codes[i].equals(value)) chosen = i;
        }
        int current = chosen;
        card.addView(tile(title, (current < 0 ? "غير محدد" : labels[current]) + (note.isEmpty() ? "" : "\n" + note), () ->
                new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(labels, current, (dialog, i) -> {
                    dialog.dismiss();
                    post("/api/sys/display", json("key", key, "value", codes[i]));
                }).setNegativeButton("إلغاء", null).show()));
    }

    private void slider(LinearLayout card, String title, String what, int value, int max) {
        TextView label = a.text(title + ": " + value, 14, a.ink());
        SeekBar bar = new SeekBar(a);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { label.setText(title + ": " + p); }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { post("/api/sys/light", json("what", what, "value", s.getProgress())); }
        });
        card.addView(label);
        card.addView(bar);
    }

    private void toggle(LinearLayout card, String title, String which, boolean on) {
        Switch s = new Switch(a);
        s.setText(title);
        s.setTextColor(a.ink());
        s.setPadding(a.dp(8), a.dp(12), a.dp(8), a.dp(12));
        s.setChecked(on);
        s.setOnCheckedChangeListener((v, checked) -> post("/api/sys/autoupdate", json("which", which, "on", checked)));
        card.addView(s);
    }

    private static JSONObject json(Object... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException e) { throw new IllegalStateException(e); }
        return o;
    }

    private void post(String path, JSONObject body) {
        remote.count = status;
        remote.request(k -> k.post(path, body), j -> {
            if (j.optInt("_s") >= 400 || !j.optBoolean("ok", true)) {
                String why = "❌ رفض الجهاز الأمر (" + j.optInt("_s") + "): " + j.optString("msg", "بلا تفاصيل");
                status.setText(why);
                a.toast(why);
                return;
            }
            a.toast("أُرسل الأمر إلى الجهاز");
            if (path.equals("/api/sys/display")) {
                pendingKey = body.optString("key");
                pendingValue = body.optString("value");
                box.postDelayed(() -> { if (open) load(); }, 2500);
            }
        });
    }

    private void checkUpdate() {
        remote.count = status;
        a.toast("جارٍ الاستعلام…");
        remote.request(k -> k.get("/api/sys/update"), j -> {
            String latest = j.optString("latest"), current = j.optString("current");
            String message = latest.isEmpty() ? j.optString("msg", "تعذر معرفة أحدث إصدار")
                    : "الإصدار الحالي: " + current + "\nعلى الخادم: " + latest
                    + (latest.equals(current) ? "\nالإصداران متطابقان." : "");
            new AlertDialog.Builder(a).setTitle("التحديثات").setMessage(message).setPositiveButton("إغلاق", null).show();
        });
    }

    private void uploadDiagnostics() {
        remote.count = status;
        remote.request(k -> k.post("/api/diag/upload", new JSONObject()), j -> {
            if (j.optInt("_s") >= 400 || !j.optBoolean("ok", true)) { a.toast("❌ " + j.optString("msg", "فشل الرفع")); return; }
            status.setText("جارٍ جمع السجل ورفعه، قد يستغرق دقيقتين…");
            waitForDiagnostics(j.optLong("since", System.currentTimeMillis()), 0);
        });
    }

    private void waitForDiagnostics(long since, int tries) {
        if (!open) return;
        if (tries > 90) { status.setText("انتهت المهلة، تحقق لاحقاً من صفحة الإدارة"); return; }
        box.postDelayed(() -> {
            if (!open) return;
            remote.count = status;
            remote.request(k -> k.get("/api/diag/result"), j -> {
                if (j.optLong("time") >= since - 2000 && !j.isNull("r_ok"))
                    status.setText("1".equals(j.optString("r_ok")) ? "✅ تم الرفع، الرقم: " + j.optString("r_id")
                            : "❌ لم ينجح رفع السجل");
                else waitForDiagnostics(since, tries + 1);
            });
        }, 2000);
    }

    /** Public keys allowed to sign in; adding one needs the PIN, as on the admin page. */
    private void keys(String service) {
        remote.count = status;
        remote.request(k -> k.get("/api/" + service), j -> {
            JSONArray found = j.optJSONArray("keys");
            if (found == null) { a.toast(j.optString("msg", "تعذرت قراءة المفاتيح")); return; }
            String[] rows = new String[found.length()];
            String[] ids = new String[found.length()];
            for (int i = 0; i < rows.length; i++) {
                JSONObject key = found.optJSONObject(i);
                rows[i] = key.optString("type") + " …" + key.optString("tail") + "\n" + key.optString("comment", "(بلا تعليق)");
                ids[i] = key.optString("n");
            }
            new AlertDialog.Builder(a)
                    .setTitle(rows.length == 0 ? "لا توجد مفاتيح" : "اضغط مفتاحاً لحذفه")
                    .setItems(rows, (d, i) -> confirm("حذف هذا المفتاح؟\n" + rows[i],
                            () -> post("/api/" + service + "/keydel", json("n", ids[i]))))
                    .setPositiveButton("➕ إضافة", (d, w) -> ask("ألصق المفتاح العام (سطر واحد)", InputType.TYPE_CLASS_TEXT,
                            text -> confirm("صاحب هذا المفتاح يستطيع التحكم الكامل بالجهاز.",
                                    () -> post("/api/" + service + "/key",
                                            json("key", text.trim(), "pin", a.prefs.getString("pin", ""))))))
                    .setNegativeButton("إغلاق", null).show();
        });
    }

    private void screenshot() {
        remote.count = status;
        byte[][] png = new byte[1][];
        remote.request(k -> { png[0] = k.bytes("/api/screenshot"); return new JSONObject(); }, j -> {
            ImageView image = new ImageView(a);
            image.setImageBitmap(BitmapFactory.decodeByteArray(png[0], 0, png[0].length));
            image.setAdjustViewBounds(true);
            new AlertDialog.Builder(a).setTitle("شاشة الجهاز").setView(image).setPositiveButton("إغلاق", null).show();
        });
    }

    private interface Text { void got(String s); }
    private void ask(String title, int type, Text then) {
        EditText e = new EditText(a);
        e.setInputType(type);
        new AlertDialog.Builder(a).setTitle(title).setView(e).setNegativeButton("إلغاء", null)
                .setPositiveButton("إرسال", (d, w) -> then.got(e.getText().toString())).show();
    }

    private void confirm(String message, Runnable then) {
        new AlertDialog.Builder(a).setTitle("تأكيد").setMessage(message).setNegativeButton("إلغاء", null)
                .setPositiveButton("متابعة", (d, w) -> then.run()).show();
    }
}
