package org.verasend;

import android.app.DownloadManager;
import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.view.*;
import android.webkit.*;
import android.widget.*;

/** The complete admin page of the device inside the app, signed in with the saved PIN. */
class Panel {
    static final int PICK = 7;
    private final MainActivity a;
    private WebView web;
    private ValueCallback<Uri[]> pending;
    private String signedIn = "";

    Panel(MainActivity activity) { a = activity; }

    boolean back() {
        if (web == null || !web.canGoBack()) return false;
        web.goBack();
        return true;
    }

    void show(LinearLayout into) {
        String address = a.prefs.getString("address", "").trim().replaceFirst("^https?://", "").replaceAll("/.*$", "");
        String pin = a.prefs.getString("pin", "");
        if (address.isEmpty() || pin.isEmpty() || !a.prefs.getBoolean("service", true)) {
            into.addView(a.text("شغّل خدمة الإرسال وأدخل العنوان ورمز PIN في الإعدادات.", 15, a.ink()));
            return;
        }
        if (web == null) create();
        if (web.getParent() != null) ((ViewGroup) web.getParent()).removeView(web);
        into.addView(a.button("🔄 إعادة تحميل وتسجيل الدخول", v -> { signedIn = ""; signIn(address, pin); }));
        into.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        if (!signedIn.equals(address + pin)) signIn(address, pin);
    }

    private void signIn(String address, String pin) {
        a.toast("جارٍ الاتصال بالجهاز…");
        new Thread(() -> {
            try {
                Kindle k = new Kindle(address);
                k.login(pin);
                a.runOnUiThread(() -> {
                    for (String part : k.cookies().split("; "))
                        if (!part.isEmpty()) CookieManager.getInstance().setCookie("http://" + address, part);
                    signedIn = address + pin;
                    web.loadUrl("http://" + address + "/");
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> a.toast("❌ تعذر الدخول: " + e.getMessage()));
            }
        }).start();
    }

    private void create() {
        web = new WebView(a);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setHorizontalScrollBarEnabled(false);
        web.setWebViewClient(new WebViewClient() {
            // phone screens: let long badges and values wrap instead of widening the page
            @Override public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent='"
                        + "html,body{max-width:100%;overflow-x:hidden}"
                        + ".chip,.badge{white-space:normal!important;max-width:100%;overflow-wrap:anywhere}"
                        + ".card,.kv,.kv>*{min-width:0;max-width:100%}"
                        + ".kv>*{overflow-wrap:anywhere}"
                        + ".kv{grid-template-columns:auto minmax(0,1fr)!important}"
                        + "';document.head.appendChild(s)})()", null);
            }

            // the signed-in view never leaves the device's own page
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String host = a.prefs.getString("address", "").trim().replaceFirst("^https?://", "").replaceAll("/.*$", "");
                if (host.equals(r.getUrl().getEncodedAuthority())) return false;
                try { a.startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); }
                catch (ActivityNotFoundException ignored) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pending != null) pending.onReceiveValue(null);
                pending = callback;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try { a.startActivityForResult(pick, PICK); }
                catch (ActivityNotFoundException e) { pending = null; return false; }
                return true;
            }
        });
        web.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (!url.startsWith("http")) { a.toast("هذا التنزيل غير مدعوم داخل التطبيق"); return; }
            try {
                String name = URLUtil.guessFileName(url, disposition, mime);
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) request.addRequestHeader("Cookie", cookie);
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(request);
                a.toast("بدأ التنزيل: " + name);
            } catch (RuntimeException e) { a.toast("تعذر التنزيل: " + e.getMessage()); }
        });
    }

    void picked(int result, Intent data) {
        if (pending == null) return;
        Uri[] uris = null;
        if (result == MainActivity.RESULT_OK && data != null) {
            ClipData many = data.getClipData();
            if (many != null) {
                uris = new Uri[many.getItemCount()];
                for (int i = 0; i < uris.length; i++) uris[i] = many.getItemAt(i).getUri();
            } else if (data.getData() != null) uris = new Uri[]{data.getData()};
        }
        pending.onReceiveValue(uris);
        pending = null;
    }
}
