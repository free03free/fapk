package org.verasend;

import android.app.AlertDialog;
import org.json.*;

/** Wallpaper, Bluetooth and storage, as on the admin page. */
class Extras {
    private final MainActivity a;
    private final Remote remote;

    Extras(MainActivity activity, Remote r) { a = activity; remote = r; }

    private void post(String path, Object... pairs) {
        JSONObject body = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) body.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException e) { throw new IllegalStateException(e); }
        remote.request(k -> k.post(path, body), j -> a.toast(
                j.optInt("_s") < 400 && j.optBoolean("ok", true) ? "✅ أُرسل الأمر" : "❌ " + j.optString("msg", "رفض الجهاز الأمر")));
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(a).setTitle(title).setNegativeButton("إغلاق", null);
    }

    void wallpaper() {
        remote.request(k -> k.get("/api/theme/list"), j -> {
            JSONArray gallery = j.optJSONArray("gallery");
            if (gallery == null) { a.toast(j.optString("msg", "تعذرت قراءة المعرض")); return; }
            String[] names = new String[gallery.length()];
            for (int i = 0; i < names.length; i++) names[i] = gallery.optJSONObject(i).optString("name");
            AlertDialog.Builder d = dialog(names.length == 0 ? "المعرض فارغ، أضف صوراً من صفحة الإدارة" : "اختر خلفية")
                    .setPositiveButton("إزالة الخلفية", (x, w) -> post("/api/theme/wallpaper/clear"));
            if (names.length > 0) d.setItems(names, (x, i) -> post("/api/theme/wallpaper/set", "name", names[i]));
            d.show();
        });
    }

    void bluetooth() {
        a.toast("جارٍ قراءة البلوتوث…");
        remote.request(k -> k.get("/api/bt?refresh=1"), j -> {
            String support = j.optString("supported");
            if (support.equals("no") || support.equals("old")) {
                a.toast(support.equals("no") ? "الجهاز لا يحتوي على Bluetooth" : "برنامج المضيف قديم، حدّث VeraDroid");
                return;
            }
            JSONArray found = j.optJSONArray("devices");
            int count = found == null ? 0 : found.length();
            String[] names = new String[count];
            for (int i = 0; i < count; i++) {
                JSONObject device = found.optJSONObject(i);
                names[i] = device.optString("name") + (device.optBoolean("connected") ? "  •  متصل"
                        : device.optBoolean("paired") ? "  •  مقترن" : "");
            }
            boolean on = j.optBoolean("on");
            AlertDialog.Builder d = dialog("بلوتوث: " + (on ? "مفتوح" : "مغلق"))
                    .setPositiveButton(on ? "إيقاف" : "تشغيل", (x, w) -> post("/api/bt/cmd", "op", on ? "disable" : "enable", "mac", ""))
                    .setNeutralButton("🔍 بحث", (x, w) -> {
                        post("/api/bt/cmd", "op", "scan", "mac", "");
                        a.toast("يستغرق البحث نحو 45 ثانية، ثم افتح البلوتوث مجدداً");
                    });
            if (count > 0) d.setItems(names, (x, i) -> device(found.optJSONObject(i)));
            d.show();
        });
    }

    private void device(JSONObject device) {
        boolean paired = device.optBoolean("paired"), connected = device.optBoolean("connected");
        String[] labels = paired ? new String[]{connected ? "قطع الاتصال" : "اتصال", "إلغاء الإقران"} : new String[]{"إقران"};
        String[] ops = paired ? new String[]{connected ? "disconnect" : "connect", "unbond"} : new String[]{"bond"};
        dialog(device.optString("name")).setItems(labels,
                (x, i) -> post("/api/bt/cmd", "op", ops[i], "mac", device.optString("mac"))).show();
    }

    void storage() {
        remote.request(k -> k.get("/api/sys/storage"), j -> {
            String text;
            if ("shared".equals(j.optString("st.mode")))
                text = "مساحة Kindle الكلية: " + size(j, "kindle_total") + "\nالمستخدم: " + size(j, "kindle_used")
                        + "\nالمتاح: " + size(j, "kindle_free");
            else if (j.has("st.total"))
                text = "مساحة Android: " + size(j, "total") + "\nالمستخدم: " + size(j, "used") + "\nالمتاح: " + size(j, "free")
                        + "\nالمتاح في Kindle: " + size(j, "kindle_free");
            else text = j.optString("msg", "تعذرت قراءة معلومات التخزين");
            dialog("التخزين").setMessage(text + "\n\nتغيير الحجم من صفحة الإدارة فقط.").show();
        });
    }

    /** The device reports sizes in MB. */
    private String size(JSONObject j, String key) {
        return android.text.format.Formatter.formatFileSize(a, j.optLong("st." + key) * 1048576L);
    }
}
