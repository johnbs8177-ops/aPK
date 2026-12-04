package com.boltfaster.app;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.webkit.*;
import android.widget.*;
import androidx.webkit.*;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final String HOME = "https://duckduckgo.com/";
    private static final String[] DNS_NAMES = {"System default", "Cloudflare", "Google", "AdGuard (blocks ads)", "Quad9 (security)", "Custom DoH URL"};
    private static final String[] DNS_URLS = {"", "https://cloudflare-dns.com/dns-query", "https://dns.google/dns-query",
            "https://dns.adguard-dns.com/dns-query", "https://dns.quad9.net/dns-query"};

    private final ArrayList<WebView> tabs = new ArrayList<>();
    private WebView web;
    private FrameLayout pages, root;
    private EditText address;
    private ProgressBar progress;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("bolt", MODE_PRIVATE);
        DnsProxy.doh = prefs.getString("doh", "");

        root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        address = new EditText(this);
        address.setSingleLine();
        address.setHint("Search or type address");
        address.setSelectAllOnFocus(true);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setOnEditorActionListener((v, a, e) -> { open(address.getText().toString()); return true; });
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pages = new FrameLayout(this);
        LinearLayout bar = new LinearLayout(this);
        button(bar, "◀", () -> { if (web.canGoBack()) web.goBack(); });
        button(bar, "▶", () -> { if (web.canGoForward()) web.goForward(); });
        button(bar, "⌂", () -> web.loadUrl(HOME));
        button(bar, "⟳", () -> web.reload());
        button(bar, "Tabs", this::showTabs);
        button(bar, "☰", this::showMenu);
        col.addView(address);
        col.addView(progress, new LinearLayout.LayoutParams(-1, 8));
        col.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1));
        col.addView(bar);
        root.addView(col);
        setContentView(root);

        Uri start = getIntent().getData();
        String first = start != null ? start.toString() : HOME;
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            try {
                int port = new DnsProxy().start();
                ProxyController.getInstance().setProxyOverride(
                        new ProxyConfig.Builder().addProxyRule("127.0.0.1:" + port).build(),
                        this::runOnUiThread, () -> newTab(first));
                return;
            } catch (Exception e) { toast("DNS setting unavailable"); }
        } else toast("Update Android System WebView to use DNS settings");
        newTab(first);
    }

    private void button(LinearLayout bar, String text, Runnable action) {
        Button btn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        btn.setText(text);
        btn.setMinWidth(0);
        btn.setOnClickListener(v -> { if (web != null) action.run(); });
        bar.addView(btn, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void newTab(String url) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        w.setWebViewClient(new WebViewClient() {
            @Override public void doUpdateVisitedHistory(WebView v, String u, boolean reload) {
                if (v == web) address.setText(u);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String scheme = r.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) return false;
                if (("tel".equals(scheme) || "mailto".equals(scheme)) && r.hasGesture()) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) { }
                }
                return true;
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) {
                if (v != web) return;
                progress.setProgress(p);
                progress.setVisibility(p == 100 ? View.INVISIBLE : View.VISIBLE);
            }
            @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                fullscreen = view;
                fullscreenCallback = cb;
                view.setBackgroundColor(0xFF000000);
                root.addView(view, new FrameLayout.LayoutParams(-1, -1));
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
            @Override public void onHideCustomView() { exitFullscreen(); }
        });
        w.setDownloadListener((u, agent, disposition, mime, length) -> {
            if (!u.startsWith("http")) { toast("This download type is not supported"); return; }
            if (mime != null && mime.startsWith("video/")) {
                new AlertDialog.Builder(this).setItems(new String[]{"Play", "Download"}, (d, i) -> {
                    if (i == 0) play(u); else download(u, agent, disposition, mime);
                }).show();
            } else download(u, agent, disposition, mime);
        });
        tabs.add(w);
        show(w);
        w.loadUrl(url);
    }

    private void show(WebView w) {
        web = w;
        pages.removeAllViews();
        pages.addView(w);
        address.setText(w.getUrl());
        progress.setVisibility(View.INVISIBLE);
    }

    private void open(String text) {
        if (web == null) return;
        String t = text.trim();
        if (!t.startsWith("http://") && !t.startsWith("https://"))
            t = t.contains(".") && !t.contains(" ") ? "https://" + t : HOME + "?q=" + Uri.encode(t);
        web.loadUrl(t);
        web.requestFocus();
        ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(address.getWindowToken(), 0);
    }

    private void showTabs() {
        String[] items = new String[tabs.size()];
        for (int i = 0; i < items.length; i++)
            items[i] = (tabs.get(i) == web ? "• " : "") + (tabs.get(i).getTitle() == null ? "New tab" : tabs.get(i).getTitle());
        new AlertDialog.Builder(this).setTitle("Tabs")
                .setItems(items, (d, i) -> show(tabs.get(i)))
                .setPositiveButton("New tab", (d, i) -> newTab(HOME))
                .setNegativeButton("Close current", (d, i) -> {
                    WebView old = web;
                    tabs.remove(old);
                    pages.removeAllViews();
                    old.destroy();
                    if (tabs.isEmpty()) newTab(HOME); else show(tabs.get(tabs.size() - 1));
                }).show();
    }

    private void showMenu() {
        new AlertDialog.Builder(this).setItems(new String[]{"DNS settings", "Video player (open link)", "Play local video", "Downloads"}, (d, i) -> {
            if (i == 0) showDns();
            else if (i == 1) ask("Video URL (mp4, m3u8)", this::play);
            else if (i == 2) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), 1);
            else startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        }).show();
    }

    private void showDns() {
        int selected = DNS_NAMES.length - 1;
        for (int i = 0; i < DNS_URLS.length; i++) if (DNS_URLS[i].equals(DnsProxy.doh)) selected = i;
        new AlertDialog.Builder(this).setTitle("DNS server")
                .setSingleChoiceItems(DNS_NAMES, selected, (d, i) -> {
                    d.dismiss();
                    if (i < DNS_URLS.length) setDns(DNS_URLS[i]);
                    else ask("https://.../dns-query", u -> {
                        if (u.startsWith("https://")) setDns(u); else toast("URL must start with https://");
                    });
                }).show();
    }

    private void setDns(String url) {
        DnsProxy.doh = url;
        prefs.edit().putString("doh", url).apply();
        web.clearCache(false);
        toast("DNS saved. Restart the app to drop open connections.");
    }

    private interface TextAction { void run(String text); }

    private void ask(String hint, TextAction action) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint(hint);
        new AlertDialog.Builder(this).setView(input)
                .setPositiveButton("OK", (d, i) -> action.run(input.getText().toString().trim()))
                .setNegativeButton("Cancel", null).show();
    }

    private void play(String url) {
        if (!url.isEmpty()) startActivity(new Intent(this, PlayerActivity.class).setData(Uri.parse(url)));
    }

    private void download(String url, String agent, String disposition, String mime) {
        try {
            String name = URLUtil.guessFileName(url, disposition, mime);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) r.addRequestHeader("Cookie", cookie);
            r.addRequestHeader("User-Agent", agent);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            toast("Downloading " + name);
        } catch (SecurityException e) {
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, 2);
            toast("Allow storage, then download again");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request == 1 && result == RESULT_OK && data != null)
            startActivity(new Intent(this, PlayerActivity.class).setData(data.getData())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private void exitFullscreen() {
        if (fullscreen == null) return;
        root.removeView(fullscreen);
        fullscreen = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        fullscreenCallback.onCustomViewHidden();
    }

    @Override public void onBackPressed() {
        if (fullscreen != null) exitFullscreen();
        else if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
