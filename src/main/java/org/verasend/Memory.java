package org.verasend;

import android.app.AlertDialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.net.URLEncoder;
import java.util.*;

/** What is using the device's RAM right now. */
class Memory {
    private final MainActivity a;
    private final Remote remote;
    private boolean everything;
    private Battery battery;
    private int generation, sort, level; // level: 0 all, 1 high, 2 medium, 3 low
    private static final String[] SORTS = {"الأكبر رام", "الأكبر معالج", "الاسم"};
    private static final String[] LEVELS = {"الكل", "🔴 مرتفع (100 MB فأكثر)", "🟠 متوسط (40 – 100 MB)", "🟢 منخفض (أقل من 40 MB)"};

    Memory(MainActivity activity, Remote r) { a = activity; remote = r; }

    private static long kb(JSONObject p) { return p.optLong("pss", p.optLong("rss")); }
    private static int levelOf(long kb) { return kb >= 100 * 1024 ? 1 : kb >= 40 * 1024 ? 2 : 3; }
    private static String mb(long kb) { return String.format(Locale.US, "%.1f MB", kb / 1024.0); }

    void show(LinearLayout into) {
        LinearLayout tools = new LinearLayout(a);
        tools.addView(a.button("🔄 تحديث", v -> remote.show()), new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(a.button(everything ? "التطبيقات فقط" : "كل العمليات", v -> { everything = !everything; remote.show(); }),
                new LinearLayout.LayoutParams(0, -2, 1));
        into.addView(tools);
        if (battery == null) battery = new Battery(a, remote);
        into.addView(a.button("📈 قياس استهلاك البطارية لكل تطبيق", v -> battery.open()));
        LinearLayout choose = new LinearLayout(a);
        choose.addView(a.button("⇅ " + SORTS[sort], v ->
                new AlertDialog.Builder(a).setTitle("ترتيب حسب").setItems(SORTS, (d, w) -> { sort = w; remote.show(); }).show()),
                new LinearLayout.LayoutParams(0, -2, 1));
        choose.addView(a.button("📊 " + (level == 0 ? "التصنيف: الكل" : LEVELS[level]), v ->
                new AlertDialog.Builder(a).setTitle("تصنيف الاستهلاك").setItems(LEVELS, (d, w) -> { level = w; remote.show(); }).show()),
                new LinearLayout.LayoutParams(0, -2, 1));
        into.addView(choose);
        TextView status = a.text("جارٍ قراءة الذاكرة…", 14, a.ink());
        ProgressBar used = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        into.addView(status);
        into.addView(used);
        TextView cpuText = a.text("", 14, a.ink());
        ProgressBar cpuBar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        into.addView(cpuText);
        into.addView(cpuBar);
        TextView batteryText = a.text("🔋 البطارية: …", 14, a.ink());
        ProgressBar batteryBar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        into.addView(batteryText);
        into.addView(batteryBar);
        ScrollView scroll = new ScrollView(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box);
        into.addView(scroll);
        remote.count = status;
        int g = ++generation;
        remote.request(k -> k.get("/api/overview"), j -> {
            JSONObject st = j.optJSONObject("status");
            int percent = st == null ? -1 : st.optInt("battery", -1);
            if (percent < 0) { batteryText.setText("🔋 البطارية: غير متوفرة"); return; }
            batteryText.setText("🔋 البطارية: " + percent + "%" + ("1".equals(st.optString("charging")) ? "  •  ⚡ قيد الشحن" : ""));
            batteryBar.setProgress(percent);
        });
        remote.request(k -> k.get("/api/procs"), j -> {
            if (g != generation) return;
            JSONArray found = j.optJSONArray("procs");
            if (found == null) { status.setText("❌ " + j.optString("msg", "تعذرت قراءة الذاكرة")); return; }
            List<JSONObject> list = new ArrayList<>();
            long shown = 0;
            double cpu = 0;
            for (int i = 0; i < found.length(); i++) {
                JSONObject p = found.optJSONObject(i);
                cpu += p.optDouble("cpu", 0); // all processes, whatever is filtered
                if (!everything && !p.optBoolean("app")) continue;
                if (level != 0 && levelOf(kb(p)) != level) continue;
                list.add(p);
                shown += kb(p);
            }
            list.sort((x, y) -> sort == 1 ? Double.compare(y.optDouble("cpu", 0), x.optDouble("cpu", 0))
                    : sort == 2 ? x.optString("name").compareToIgnoreCase(y.optString("name"))
                    : Long.compare(kb(y), kb(x)));
            long total = j.optLong("memTotal"), free = j.optLong("memAvail");
            status.setText("المستخدم: " + mb(total - free) + " من " + mb(total) + "\nالمتاح: " + mb(free)
                    + "\n" + (everything ? "العمليات: " : "التطبيقات: ") + list.size() + "  •  مجموعها " + mb(shown));
            used.setProgress(total > 0 ? (int) ((total - free) * 100 / total) : 0);
            cpuText.setText("⚙️ المعالج: " + String.format(Locale.US, "%.0f%%", Math.min(100, cpu)) + " (مجموع العمليات لحظة القراءة)");
            cpuBar.setProgress((int) Math.min(100, cpu));
            for (JSONObject p : list) box.addView(row(p, total));
        });
    }

    private View row(JSONObject p, long total) {
        String pkg = p.optString("pkg"), name = p.optString("name");
        boolean app = p.optBoolean("app") && !pkg.isEmpty();
        boolean canStop = app && !pkg.startsWith("com.veradroid");
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
        row.setBackground(a.round(a.surface(), 16));
        ImageView icon = new ImageView(a);
        icon.setImageResource(android.R.drawable.sym_def_app_icon);
        if (app) remote.icon(pkg, icon);
        row.addView(icon, new LinearLayout.LayoutParams(a.dp(44), a.dp(44)));
        String percent = total > 0 ? String.format(Locale.US, " (%.1f%%)", kb(p) * 100.0 / total) : "";
        String state = p.optString("state");
        state = state.equals("R") ? "تعمل" : state.equals("S") ? "في الانتظار" : state.equals("D") ? "تنتظر القرص"
                : state.equals("T") || state.equals("t") ? "متوقفة مؤقتاً" : state;
        String info = name + "\n" + new String[]{"🔴", "🟠", "🟢"}[levelOf(kb(p)) - 1] + " " + mb(kb(p)) + percent + "\n⚙️ CPU " + p.optString("cpu", "0") + "%  •  PID "
                + p.optString("pid") + "  •  " + state + (app ? "\n" + pkg : "");
        LinearLayout details = new LinearLayout(a);
        details.setOrientation(LinearLayout.VERTICAL);
        details.addView(a.text(info, 13, a.ink()));
        details.addView(usage("RAM", total > 0 ? kb(p) * 100.0 / total : 0));
        details.addView(usage("CPU", p.optDouble("cpu", 0)));
        row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        if (canStop) row.addView(a.button("إيقاف", v -> new AlertDialog.Builder(a).setTitle("إيقاف " + name)
                .setMessage("سيضيع المحتوى غير المحفوظ في التطبيق.")
                .setPositiveButton("إيقاف", (d, w) -> stop(pkg))
                .setNegativeButton("إلغاء", null).show()));
        LinearLayout outer = new LinearLayout(a);
        outer.setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3));
        outer.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return outer;
    }

    private View usage(String label, double percent) {
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(a.text(label, 10, Color.GRAY), new LinearLayout.LayoutParams(a.dp(48), -2));
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgress((int) Math.min(100, Math.ceil(percent)));
        line.addView(bar, new LinearLayout.LayoutParams(0, -2, 1));
        return line;
    }

    private void stop(String pkg) {
        remote.request(k -> k.post("/api/app/stop", new JSONObject().put("pkg", pkg)), j -> {
            boolean ok = j.optInt("_s") < 400 && j.optBoolean("ok", true);
            a.toast(ok ? "✅ أُرسل أمر الإيقاف" : "❌ " + j.optString("msg", "رفض الجهاز الأمر"));
            if (ok) a.content.postDelayed(() -> { if (a.tab == 3) remote.show(); }, 2000);
        });
    }
}
