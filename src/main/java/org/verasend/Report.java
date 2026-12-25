package org.verasend;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** One text report about the phone and the veraDroid device, to copy or save. */
class Report {
    static void open(MainActivity a) {
        String address = a.prefs.getString("address", ""), pin = a.prefs.getString("pin", "");
        Battery meter = Battery.current;
        String battery = meter == null ? "لم يبدأ قياس البطارية" : meter.report();
        a.toast("جارٍ الفحص… انتظر أكثر من دقيقة ولا تغلق التطبيق");
        new Thread(() -> {
            String text = build(address, pin, battery);
            a.runOnUiThread(() -> { if (!a.isFinishing() && !a.isDestroyed()) show(a, text); });
        }).start();
    }

    private static String build(String address, String pin, String battery) {
        StringBuilder s = new StringBuilder("=== تقرير تشخيص VeraSend ===\n");
        s.append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()));
        s.append("\nالهاتف: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" — Android ").append(Build.VERSION.RELEASE);
        int summaryAt = s.length();
        s.append("\n\n## قياس البطارية\n").append(battery);
        try {
            if (address.isEmpty() || pin.isEmpty()) throw new IOException("العنوان أو رمز PIN غير مُدخل");
            Kindle k = new Kindle(address);
            k.login(pin);
            k.fetchToken();
            add(s, k, "نظرة عامة", "/api/overview");
            add(s, k, "العمليات", "/api/procs");
            add(s, k, "التطبيقات المثبتة", "/api/apps2?system=1");
            s.insert(summaryAt, summary(k));
            s.append("\n\n## المعالج لكل عملية خلال دقيقة\n").append(cpuMinute(k));
            for (String log : new String[]{"main", "update", "ssh", "fsck"})
                add(s, k, "السجل: " + log, "/api/log?which=" + log + "&n=200");
        } catch (Exception e) {
            s.append("\n\n❌ تعذر الاتصال بالجهاز: ").append(e);
        }
        return clean(s.toString());
    }

    private static String summary(Kindle k) {
        try {
            JSONObject o = k.get("/api/overview");
            JSONObject mem = o.getJSONObject("mem"), status = o.getJSONObject("status"), data = o.getJSONObject("data");
            long free = mem.getLong("MemAvailable") / 1024;
            return "\n\n## الملخص\nالرام المتاح: " + free + " MB" + (free >= 100 ? " (جيد)" : free >= 50 ? " (متوسط)" : " (قليل)")
                    + "\nالتخزين الفارغ: " + data.getLong("free") / 1048576 + " MB"
                    + "\nالبطارية: " + status.optString("battery", "؟") + "%  •  النقصان في الساعة: " + status.optString("batdrain", "؟") + "%";
        } catch (Exception e) {
            return "\n\n## الملخص\nتعذر إعداده: " + e;
        }
    }

    /** Two readings a minute apart: real CPU time, not a single instant. */
    private static String cpuMinute(Kindle k) {
        try {
            Map<String, Long> before = new HashMap<>();
            JSONArray first = k.get("/api/procs").getJSONArray("procs");
            for (int i = 0; i < first.length(); i++) {
                JSONObject p = first.getJSONObject(i);
                if (p.has("ticks")) before.put(p.optString("pid") + ":" + p.optString("name"), p.getLong("ticks"));
            }
            if (before.isEmpty()) return "غير متوفر: يلزم تثبيت تحديث VeraHome على الجهاز";
            Thread.sleep(60000);
            JSONArray second = k.get("/api/procs").getJSONArray("procs");
            List<String[]> used = new ArrayList<>();
            for (int i = 0; i < second.length(); i++) {
                JSONObject p = second.getJSONObject(i);
                Long old = before.get(p.optString("pid") + ":" + p.optString("name"));
                if (old == null || !p.has("ticks")) continue;
                long spent = p.getLong("ticks") - old;
                if (spent > 0) used.add(new String[]{p.optString("name"), String.valueOf(spent)});
            }
            used.sort((x, y) -> Long.compare(Long.parseLong(y[1]), Long.parseLong(x[1])));
            StringBuilder s = new StringBuilder("(بالثواني، ويشمل تكلفة القراءة نفسها)");
            for (String[] line : used)
                s.append('\n').append(line[0]).append(": ").append(String.format(Locale.US, "%.2f", Long.parseLong(line[1]) / 100.0));
            return s.toString();
        } catch (Exception e) {
            return "فشل القياس: " + e;
        }
    }

    private static void add(StringBuilder s, Kindle k, String title, String path) {
        s.append("\n\n## ").append(title).append('\n');
        try {
            JSONObject j = k.get(path);
            j.remove("wifiList"); // names of nearby Wi-Fi networks, the neighbours' included
            s.append(path.startsWith("/api/log") && j.has("text") ? j.optString("text") : j.toString(1));
        } catch (Exception e) {
            s.append("فشلت القراءة: ").append(e);
        }
    }

    /** Hides addresses and secrets before the text leaves the phone. */
    private static String clean(String s) {
        return s.replaceAll("(?i)\\b([0-9a-f]{2}:){5}[0-9a-f]{2}\\b", "[MAC]")
                .replaceAll("\\b(\\d{1,3}\\.){3}\\d{1,3}\\b", "[IP]")
                .replaceAll("\\b[BG][0-9A-Z]{15}\\b", "[SERIAL]")
                .replaceAll("(?im)((pin|token|passw\\w*|cookie|ssid|serial|psk|secret)\\w*\"?\\s*[:=]\\s*).*$", "$1[مخفي]");
    }

    private static void show(MainActivity a, String text) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(a.button("📋 نسخ التقرير", v -> copy(a, text)));
        box.addView(a.button("💾 حفظ في التنزيلات", v -> save(a, text)));
        TextView view = a.text(text, 11, a.ink());
        view.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(a);
        scroll.addView(view);
        box.addView(scroll);
        new AlertDialog.Builder(a).setTitle("تقرير التشخيص").setView(box).setPositiveButton("إغلاق", null).show();
    }

    private static void copy(MainActivity a, String text) {
        try {
            ClipboardManager c = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            c.setPrimaryClip(ClipData.newPlainText("VeraSend", text));
            a.toast("تم النسخ");
        } catch (RuntimeException e) {
            a.toast("التقرير كبير على النسخ، استعمل الحفظ");
        }
    }

    private static void save(MainActivity a, String text) {
        String name = "VeraSend-report-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                ContentResolver resolver = a.getContentResolver();
                Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new IOException("تعذر إنشاء الملف");
                try (OutputStream out = resolver.openOutputStream(uri)) { out.write(text.getBytes("UTF-8")); }
            } else {
                String permission = android.Manifest.permission.WRITE_EXTERNAL_STORAGE;
                if (a.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                    a.requestPermissions(new String[]{permission}, 7);
                    a.toast("اسمح بالوصول ثم اضغط حفظ مرة أخرى");
                    return;
                }
                File folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                folder.mkdirs();
                try (OutputStream out = new FileOutputStream(new File(folder, name))) { out.write(text.getBytes("UTF-8")); }
            }
            a.toast("حُفظ في التنزيلات: " + name);
        } catch (Exception e) {
            a.toast("فشل الحفظ: " + e.getMessage());
        }
    }
}
