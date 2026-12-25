package org.verasend;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.*;
import java.util.*;

/** Estimates which apps drain the battery: CPU samples over time, weighed against the drop in charge. */
class Battery {
    private static final int EVERY = 30000;
    private final MainActivity a;
    private final Remote remote;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Map<String, Double> cpu = new HashMap<>();
    private final Map<String, Long> ticks = new HashMap<>(); // cumulative CPU ticks per process, last reading
    private boolean oldHome;
    private double all;
    private int samples, first = -1, last = -1, run;
    private boolean running, charged;
    private long started, updated;

    static Battery current; // read by the diagnostics report

    Battery(MainActivity activity, Remote r) { a = activity; remote = r; current = this; }

    void open() {
        AlertDialog.Builder d = new AlertDialog.Builder(a).setTitle("🔋 قياس البطارية (تقديري)")
                .setMessage(report()).setNegativeButton("إغلاق", null)
                .setNeutralButton("⚙️ إعدادات Android", (x, w) -> remote.request(
                        k -> k.post("/api/open", new JSONObject().put("pkg", "com.android.settings")),
                        j -> a.toast(j.optBoolean("ok") ? "افتح «البطارية» على الجهاز" : j.optString("msg", "تعذر الفتح"))))
                .setPositiveButton(running ? "⏹ إيقاف القياس" : "▶️ بدء قياس جديد", (x, w) -> {
                    if (running) stop(); else start();
                });
                d.show();
    }

    private void start() {
        cpu.clear();
        ticks.clear();
        oldHome = false;
        all = 0;
        samples = 0;
        first = last = -1;
        charged = false;
        running = true;
        started = updated = SystemClock.elapsedRealtime();
        sample(++run);
        a.toast("بدأ القياس. اترك التطبيق مفتوحاً 30 دقيقة على الأقل");
    }

    private void stop() {
        running = false;
        run++;
        timer.removeCallbacksAndMessages(null);
        open();
    }

    private void sample(int id) {
        if (id != run || a.isDestroyed()) return;
        remote.request(k -> new JSONObject().put("o", k.get("/api/overview")).put("p", k.get("/api/procs")), j -> {
            if (id != run) return;
            add(j);
        });
        timer.postDelayed(() -> sample(id), EVERY);
    }

    private void add(JSONObject j) {
        JSONObject status = j.optJSONObject("o").optJSONObject("status");
        int level = status == null ? -1 : status.optInt("battery", -1);
        if (level >= 0) {
            if (first < 0) first = level;
            last = level;
        }
        if (status != null && "1".equals(status.optString("charging"))) charged = true;
        JSONArray found = j.optJSONObject("p").optJSONArray("procs");
        if (found == null) return;
        Map<String, Long> current = new HashMap<>();
        for (int i = 0; i < found.length(); i++) {
            JSONObject p = found.optJSONObject(i);
            if (!p.has("ticks")) {
                oldHome = true;
                continue;
            }
            String name = p.optString("name"), key = p.optInt("pid") + ":" + name;
            long total = p.optLong("ticks");
            current.put(key, total);
            Long before = ticks.get(key);
            if (before == null || total < before) continue; // first reading of this process
            double value = (total - before) / 100.0; // Linux reports 100 ticks per second
            all += value;
            if (p.optBoolean("app")) cpu.put(name, (cpu.containsKey(name) ? cpu.get(name) : 0) + value);
        }
        ticks.clear();
        ticks.putAll(current);
        samples++;
        updated = SystemClock.elapsedRealtime();
    }

    String report() {
        if (samples == 0) return "يقرأ نشاط المعالج والبطارية كل 30 ثانية، ثم يوزع الانخفاض على التطبيقات حسب نشاطها."
                + (running ? "\n\nبانتظار أول قراءة…" : "\n\nافصل الشاحن قبل البدء.");
        if (oldHome) return "⚠️ واجهة الجهاز قديمة ولا ترسل وقت المعالج. ثبّت VeraHome المعدّلة ثم ابدأ قياساً جديداً.";
        long minutes = (updated - started) / 60000;
        int drop = first < 0 ? 0 : first - last;
        StringBuilder s = new StringBuilder("المدة: " + minutes + " دقيقة  •  القراءات: " + samples
                + "\nانخفاض البطارية: " + (first < 0 ? "غير معروف" : drop + "%"));
        if (!charged && drop > 0 && minutes >= 30) {
            double hourly = drop * 60.0 / minutes;
            s.append(String.format(Locale.US, "\nمعدل الاستهلاك: %.1f%% في الساعة\nالمتبقي تقريباً: %.1f ساعة", hourly, last / hourly));
        }
        if (charged) s.append("\n⚠️ وُصل الشاحن أثناء القياس، فالنسبة غير صالحة");
        else if (minutes < 30 || drop < 3) s.append("\n⚠️ البيانات قليلة، انتظر أكثر");
        List<Map.Entry<String, Double>> order = new ArrayList<>(cpu.entrySet());
        order.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        s.append("\n\nالأكثر استعمالاً للمعالج:");
        for (int i = 0; i < order.size() && i < 10; i++) {
            double share = all > 0 ? order.get(i).getValue() / all : 0;
            s.append("\n").append(i + 1).append(". ").append(order.get(i).getKey())
                    .append(String.format(Locale.US, " — %.0f%%  (≈ %.0f ثانية معالج)", share * 100, order.get(i).getValue()));
        }
        s.append("\n\nتقدير فقط: لا يحسب استهلاك الشاشة وWi-Fi لكل تطبيق، والقياس نفسه يستهلك قليلاً.");
        return s.toString();
    }
}
