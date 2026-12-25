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

    DeviceSettings(MainActivity activity, Remote r) { a = activity; remote = r; }

    void show() {
        open = true;
        a.content.removeAllViews();
        ScrollView scroll = new ScrollView(a);
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(14));
        scroll.addView(box);
        a.content.addView(scroll);
        load();
    }

    private void load() {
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

        LinearLayout adv = a.section(box, "الاتصال المتقدم");
        adv.addView(a.button("تشغيل SSH", v -> post("/api/ssh/start", new JSONObject())));
        adv.addView(a.button("إيقاف SSH", v -> post("/api/ssh/stop", new JSONObject())));
        adv.addView(a.button("تشغيل ADB اللاسلكي (30 دقيقة)", v -> confirm("يفتح تحكماً كاملاً بالجهاز عبر الشبكة.",
                () -> post("/api/adb/start", json("pin", a.prefs.getString("pin", ""), "min", 30)))));
        adv.addView(a.button("إيقاف ADB", v -> post("/api/adb/stop", new JSONObject())));

        LinearLayout power = a.section(box, "الطاقة");
        power.addView(a.button("🔁 إعادة تشغيل Android", v -> confirm("سينقطع الاتصال، ثم أعد تشغيل صفحة الإدارة.",
                () -> post("/api/sys/restart", new JSONObject()))));
        power.addView(a.button("↩️ العودة إلى Kindle", v -> confirm("سيتوقف Android وتنقطع الصفحة حتى تفتح VeraDroid.",
                () -> post("/api/sys/exit", new JSONObject()))));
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
        card.addView(a.button(title + (current < 0 ? "" : ":  " + labels[current]), v ->
                new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(labels, current, (dialog, i) -> {
                    dialog.dismiss();
                    post("/api/sys/display", json("key", key, "value", codes[i]));
                }).setNegativeButton("إلغاء", null).show()));
        if (!note.isEmpty()) card.addView(a.text(note, 11, Color.GRAY));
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
            a.toast(j.optBoolean("ok", true) ? "أُرسل الأمر إلى الجهاز" : j.optString("msg", "رفض الجهاز الأمر"));
            if (path.equals("/api/sys/display")) box.postDelayed(() -> { if (open) load(); }, 1500);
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
