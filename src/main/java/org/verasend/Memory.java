package org.verasend;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** What is using the device's RAM right now. */
class Memory {
    private final MainActivity a;
    private final Remote remote;
    private Battery battery;
    private int generation;
    private boolean everything;

    Memory(MainActivity activity, Remote r) { a = activity; remote = r; }

    private static String mb(long kb) { return Math.round(kb / 1024.0) + " MB"; }

    void show(LinearLayout into) {
        if (battery == null) battery = new Battery(a, remote);
        TextView status = a.text("جارٍ القراءة…", 17, a.ink());
        status.setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(4));
        ProgressBar used = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        into.addView(status);
        into.addView(used);
        LinearLayout tools = new LinearLayout(a);
        tools.addView(a.button("🔄 تحديث", v -> remote.show()), new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(a.button("🔋 قياس البطارية", v -> battery.open()), new LinearLayout.LayoutParams(0, -2, 1));
        into.addView(tools);
        into.addView(a.button(everything ? "عرض التطبيقات فقط" : "عرض كل العمليات", v -> { everything = !everything; remote.show(); }));
        ScrollView scroll = new ScrollView(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box);
        into.addView(scroll);
        remote.count = status;
        int g = ++generation;
        remote.request(k -> {
            JSONObject first = k.get("/api/procs");
            Thread.sleep(5000);
            return new JSONObject().put("f", first).put("p", k.get("/api/procs"))
                    .put("a", k.get("/api/apps2?system=1")).put("o", k.get("/api/overview"));
        }, j -> {
            if (g != generation) return;
            JSONObject answer = j.optJSONObject("p");
            JSONArray found = answer.optJSONArray("procs");
            if (found == null) { status.setText("❌ " + answer.optString("msg", "تعذرت القراءة")); return; }
            Map<String, String> labels = new HashMap<>();
            JSONArray apps = j.optJSONObject("a").optJSONArray("apps");
            for (int i = 0; apps != null && i < apps.length(); i++) {
                JSONObject app = apps.optJSONObject(i);
                labels.put(app.optString("pkg"), app.optString("label"));
            }
            Map<String, Long> before = new HashMap<>();
            JSONArray first = j.optJSONObject("f").optJSONArray("procs");
            for (int i = 0; first != null && i < first.length(); i++) {
                JSONObject p = first.optJSONObject(i);
                if (p.has("ticks")) before.put(p.optInt("pid") + ":" + p.optString("name"), p.optLong("ticks"));
            }
            Map<String, Long> memory = new HashMap<>(); // one line per app, all its processes together
            Map<String, Double> cpu = new HashMap<>();
            Map<String, StringBuilder> details = new HashMap<>();
            Set<String> appKeys = new HashSet<>();
            for (int i = 0; i < found.length(); i++) {
                JSONObject p = found.optJSONObject(i);
                String pkg = p.optString("pkg");
                boolean app = p.optBoolean("app") && !pkg.isEmpty();
                if (!app && !everything) continue;
                String key = app ? pkg : p.optString("name");
                if (app) appKeys.add(key);
                long kb = p.optLong("pss", p.optLong("rss"));
                Long old = before.get(p.optInt("pid") + ":" + p.optString("name"));
                // ticks are hundredths of a second, so ticks over 5 seconds / 5 = percent of one core
                double use = old != null && p.has("ticks") ? Math.max(0, p.optLong("ticks") - old) / 5.0 : p.optDouble("cpu", 0);
                memory.put(key, (memory.containsKey(key) ? memory.get(key) : 0) + kb);
                cpu.put(key, (cpu.containsKey(key) ? cpu.get(key) : 0) + use);
                if (!details.containsKey(key)) details.put(key, new StringBuilder());
                details.get(key).append(p.optString("name")).append("\nPID: ").append(p.optInt("pid"))
                        .append("\nالحالة: ").append(p.optString("state", "؟"))
                        .append("\nالرام: ").append(mb(kb))
                        .append("\nالمعالج: ").append(String.format(Locale.US, "%.1f%%", use)).append("\n\n");
            }
            boolean steady = !before.isEmpty();
            long total = answer.optLong("memTotal"), free = answer.optLong("memAvail");
            String verdict = free >= 100 * 1024 ? "✅ الذاكرة جيدة" : free >= 50 * 1024 ? "⚠️ الذاكرة متوسطة" : "❗ الذاكرة شبه ممتلئة";
            JSONObject device = j.optJSONObject("o").optJSONObject("status");
            int percent = device == null ? -1 : device.optInt("battery", -1);
            status.setText(verdict + "\nالمتاح " + mb(free) + " من " + mb(total)
                    + (percent < 0 ? "" : "\nبطارية الجهاز " + percent + "%"));
            double sum = 0;
            for (double value : cpu.values()) sum += value;
            status.append("\n" + String.format(Locale.US, "المعالج: %.1f%%", sum) + (steady ? " (خلال 5 ثوانٍ)" : " (لقطة لحظية)"));
            used.setProgress(total > 0 ? (int) ((total - free) * 100 / total) : 0);
            List<String> order = new ArrayList<>(memory.keySet());
            order.sort((x, y) -> Long.compare(memory.get(y), memory.get(x)));
            for (String pkg : order) {
                String label = labels.containsKey(pkg) ? labels.get(pkg) : pkg;
                String line = String.format(Locale.US, "الرام %s (%.1f%%) • المعالج %.1f%%",
                        mb(memory.get(pkg)), total > 0 ? memory.get(pkg) * 100.0 / total : 0, cpu.get(pkg));
                box.addView(row(pkg, label, line, details.get(pkg).toString().trim(), appKeys.contains(pkg)));
            }
        });
    }

    private View row(String pkg, String name, String line, String details, boolean app) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
        row.setBackground(a.round(a.surface(), 16));
        ImageView icon = new ImageView(a);
        icon.setImageResource(android.R.drawable.sym_def_app_icon);
        remote.icon(pkg, icon);
        row.addView(icon, new LinearLayout.LayoutParams(a.dp(44), a.dp(44)));
        TextView info = a.text(name + "\n" + line, 15, a.ink());
        info.setPadding(a.dp(12), 0, a.dp(12), 0);
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        boolean system = !app || pkg.equals("android") || pkg.startsWith("com.android.") || pkg.startsWith("com.veradroid");
        if (!system) row.addView(a.button("إيقاف", v -> new AlertDialog.Builder(a).setTitle("إيقاف " + name)
                .setMessage("سيضيع المحتوى غير المحفوظ في التطبيق.")
                .setPositiveButton("إيقاف", (d, w) -> stop(pkg))
                .setNegativeButton("إلغاء", null).show()));
        row.setOnClickListener(v -> new AlertDialog.Builder(a).setTitle(name).setMessage(details)
                .setPositiveButton("إغلاق", null).show());
        LinearLayout outer = new LinearLayout(a);
        outer.setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3));
        outer.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return outer;
    }

    private void stop(String pkg) {
        remote.request(k -> k.post("/api/app/stop", new JSONObject().put("pkg", pkg)), j -> {
            boolean ok = j.optInt("_s") < 400 && j.optBoolean("ok", true);
            a.toast(ok ? "✅ أُرسل أمر الإيقاف" : "❌ " + j.optString("msg", "رفض الجهاز الأمر"));
            if (ok) a.content.postDelayed(() -> { if (a.tab == 3) remote.show(); }, 2000);
        });
    }
}
