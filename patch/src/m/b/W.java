package m.b;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.content.res.Configuration;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.util.Rational;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.StorageController;
import org.mozilla.geckoview.WebResponse;
import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.MediaSession;
import org.mozilla.geckoview.WebRequest;
import org.mozilla.geckoview.WebRequestError;

public class W extends P {
    private static final int F_LOGIN = 1;
    private static final int F_DATA = 2;
    private static final int F_CACHE = 4;
    private static final long CACHE_CAP = 150L * 1024 * 1024;
    private static final int MAX_LIVE = 4;
    private static final int REQ_FILE = 4101;
    private static final int REQ_PERM = 4102;
    private static final int REQ_DL_PERM = 4103;
    private static final String ACT_SVC_DL = "m.b.SVC_DL";
    private static final String ACT_SVC_MEDIA = "m.b.SVC_MEDIA";
    private static final String ACT_DL_CANCEL = "m.b.DL_CANCEL";
    private static final String ACT_M_TOGGLE = "m.b.M_TOGGLE";
    private static final String ACT_M_STOP = "m.b.M_STOP";

    private static GeckoRuntime rt;
    private static final ConcurrentLinkedQueue<DlTask> dlQ = new ConcurrentLinkedQueue<>();
    private static volatile boolean dlBusy;
    private static GeckoWebExecutor exec;
    private static volatile Service svc;
    private static volatile boolean dlCancel;
    private static volatile InputStream activeDlIn;
    private static volatile MediaSession activeMs;
    private static volatile boolean mediaPlaying;
    private static volatile boolean mediaSvcOn;
    private static volatile String mediaTitle = "Media";
    private static PowerManager.WakeLock wakeLock;
    private static volatile boolean userPaused;
    private static volatile boolean appInBg;
    private static volatile long bgAt;
    private static volatile int bgRetries;

    private Activity act;
    private SharedPreferences sp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Tab> tabs = new ArrayList<>();
    private int cur = -1;
    private boolean isFull;
    private boolean bgPlay;
    private float dens;

    private LinearLayout topBar;
    private LinearLayout findBar;
    private EditText urlBox;
    private EditText findBox;
    private TextView siteBtn;
    private TextView tabBtn;
    private View progBar;
    private GeckoView gv;

    private GeckoResult<GeckoSession.PromptDelegate.PromptResponse> fileRes;
    private GeckoSession.PromptDelegate.FilePrompt filePrompt;
    private GeckoSession.PermissionDelegate.Callback permCb;
    private DlTask pendingDl;

    static final class Tab {
        String url = "";
        String title = "New Tab";
        boolean priv = true;
        boolean desktop;
        boolean canBack;
        long used;
        int lastScrollY;
        long lastBarToggle;
        GeckoSession.SessionState state;
        GeckoSession sess;
    }

    static final class DlTask {
        final String url;
        final String name;
        final long total;
        final InputStream body;
        DlTask(String u, String n, long t, InputStream b) {
            url = u; name = n; total = t; body = b;
        }
    }

    @Override
    public void onCreate(Activity a, Bundle b) {
        act = a;
        sp = a.getApplicationContext().getSharedPreferences("mb_w", 0);
        dens = a.getResources().getDisplayMetrics().density;
        bgPlay = sp.getBoolean("bg_play", false);
        if (rt == null) {
            sweepProfileDisk(a.getApplicationContext());
            File cfg = new File(a.getApplicationContext().getFilesDir(), "gv_opt.yml");
            try (FileOutputStream fos = new FileOutputStream(cfg)) {
                fos.write(("prefs:\n"
                    + "  fission.autostart: false\n"
                    + "  fission.webContentIsolationStrategy: 0\n"
                    + "  dom.ipc.processCount: 1\n"
                    + "  dom.ipc.processCount.webIsolated: 1\n"
                    + "  dom.ipc.processPrelaunch.enabled: false\n"
                    + "  dom.ipc.keepProcessesAlive.web: 0\n"
                    + "  browser.tabs.unloadOnLowMemory: false\n"
                    + "  browser.sessionhistory.max_total_viewers: 0\n"
                    + "  browser.cache.memory.capacity: 16384\n"
                    + "  browser.cache.memory.max_entry_size: 2048\n"
                    + "  image.mem.surfacecache.max_size_kb: 24576\n"
                    + "  image.mem.min_discard_timeout_ms: 15000\n"
                    + "  media.memory_cache_max_size: 16384\n"
                    + "  javascript.options.mem.high_water_mark: 48\n"
                    + "  dom.min_background_timeout_value: 10000\n"
                    + "  network.prefetch-next: false\n"
                    + "  network.dns.disablePrefetch: true\n"
                    + "  network.predictor.enabled: false\n"
                    + "  toolkit.telemetry.enabled: false\n"
                    + "  datareporting.healthreport.uploadEnabled: false\n"
                    + "  media.block-autoplay-until-in-foreground: false\n"
                    + "  browser.cache.disk.enable: true\n"
                    + "  browser.cache.disk.smart_size.enabled: false\n"
                    + "  browser.cache.disk.capacity: 153600\n"
                    + "  browser.cache.disk.max_entry_size: 51200\n"
                    + "  browser.cache.disk_cache_ssl: true\n"
                    + "  browser.cache.offline.enable: true\n"
                    + "  media.cache_size: 32768\n"
                    + "  dom.serviceWorkers.enabled: true\n"
                    + "  places.history.enabled: false\n"
                    + "  browser.formfill.enable: false\n"
                    + "  browser.safebrowsing.malware.enabled: false\n"
                    + "  browser.safebrowsing.phishing.enabled: false\n"
                    + "  browser.safebrowsing.downloads.enabled: false\n"
                    + "  browser.safebrowsing.blockedURIs.enabled: false\n"
                    + "  gfx.webrender.program-binary-disk: false\n"
                    + "  browser.sessionstore.interval: 600000\n").getBytes("UTF-8"));
            } catch (Exception ignored) {}
            GeckoRuntimeSettings gs = new GeckoRuntimeSettings.Builder()
                .configFilePath(cfg.getAbsolutePath())
                .consoleOutput(false)
                .aboutConfigEnabled(false)
                .remoteDebuggingEnabled(false)
                .javaScriptEnabled(true)
                .doubleTapZoomingEnabled(true)
                .inputAutoZoomEnabled(false)
                .build();
            rt = GeckoRuntime.create(a.getApplicationContext(), gs);
            exec = new GeckoWebExecutor(rt);
            StorageController sc = rt.getStorageController();
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                if (e.getKey().startsWith("s_") && (e.getValue() instanceof Integer)) {
                    int f = (Integer) e.getValue();
                    long cf = 0;
                    if ((f & F_LOGIN) == 0) cf |= StorageController.ClearFlags.COOKIES | StorageController.ClearFlags.AUTH_SESSIONS;
                    if ((f & F_DATA) == 0) cf |= StorageController.ClearFlags.DOM_STORAGES;
                    if ((f & F_CACHE) == 0) cf |= StorageController.ClearFlags.ALL_CACHES;
                    if (cf != 0) sc.clearDataFromHost(e.getKey().substring(2), cf);
                }
            }
        }
        buildUi();
        applySysUi();
        restoreTabs();
        String ext = extractIntentUrl(a.getIntent());
        if (ext != null) {
            openNewTab(ext, true);
        } else if (tabs.isEmpty()) {
            openNewTab("", true);
        } else {
            selectTab(Math.max(0, Math.min(cur, tabs.size() - 1)), true);
        }
    }

    @Override
    public void onNewIntent(Intent i) {
        String ext = extractIntentUrl(i);
        if (ext != null) openNewTab(ext, true);
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        if (f && isFull) applySysUi();
    }

   @Override
    public void onStart() {
        appInBg = false;
        bgRetries = 0;
        if (mediaSvcOn && !mediaPlaying) stopMediaService();
        Tab t = curTab();
        if (t != null && t.sess != null) {
            t.sess.setActive(true);
            t.sess.setFocused(true);
        }
    }

    @Override
    public void onStop() {
        appInBg = true;
        bgAt = System.currentTimeMillis();
        bgRetries = 0;
        Tab t = curTab();
        if (t != null && t.sess != null) {
            if (bgPlay && (mediaPlaying || activeMs != null)) {
                t.sess.setActive(true);
                startMediaService();
            } else {
                t.sess.setFocused(false);
                t.sess.setActive(false);
            }
        }
        saveTabs();
    }

    @Override
    public void onUserLeaveHint() {
        if (isFull || (mediaPlaying && !bgPlay)) enterPip();
    }

    private void enterPip() {
        if (act == null) return;
        if (!act.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            Toast.makeText(act, "PiP not supported", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            PictureInPictureParams p = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(16, 9))
                .build();
            act.enterPictureInPictureMode(p);
        } catch (Exception e) {
            Toast.makeText(act, "PiP error: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onPipChanged(boolean pip, Configuration c) {
        if (topBar == null) return;
        if (pip) {
            topBar.setVisibility(View.GONE);
            findBar.setVisibility(View.GONE);
            progBar.setVisibility(View.GONE);
            Tab t = curTab();
            if (t != null && t.sess != null) t.sess.setActive(true);
        } else if (!isFull) {
            topBar.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onTrimMemory(int l) {
    }

    @Override
    public void onLowMemory() {
    }

    private void evictOldestTab() {
        int oldIdx = -1;
        long minUsed = Long.MAX_VALUE;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (i != cur && t.sess != null && t.used < minUsed) {
                minUsed = t.used;
                oldIdx = i;
            }
        }
        if (oldIdx >= 0) {
            Tab t = tabs.get(oldIdx);
            t.sess.close();
            t.sess = null;
        }
    }

    private void enforceTabLimit() {
        int live = 0;
        for (Tab t : tabs) if (t.sess != null) live++;
        while (live > MAX_LIVE) {
            int before = live;
            evictOldestTab();
            live = 0;
            for (Tab t : tabs) if (t.sess != null) live++;
            if (live >= before) break;
        }
    }

    private void handleProcLoss(Tab t) {
        if (t == curTab()) {
            if (t.sess != null) {
                gv.releaseSession();
                t.sess.close();
                t.sess = null;
            }
            t.sess = createSession(t);
            t.sess.open(rt);
            gv.setSession(t.sess);
            t.sess.setActive(true);
            t.sess.setFocused(true);
            if (t.state != null) t.sess.restoreState(t.state);
            else if (!t.url.isEmpty()) t.sess.loadUri(t.url);
        } else if (t.sess != null) {
            t.sess.close();
            t.sess = null;
        }
    }

    @Override
    public void onDestroy() {
        saveTabs();
        if (gv != null) gv.releaseSession();
        for (Tab t : tabs) {
            if (t.sess != null) {
                t.sess.close();
                t.sess = null;
            }
        }
    }

    @Override
    public boolean onBackPressed() {
        Tab t = curTab();
        if (isFull && t != null && t.sess != null) {
            t.sess.exitFullScreen();
            return true;
        }
        if (findBar.getVisibility() == View.VISIBLE) {
            closeFind();
            return true;
        }
        if (t != null && t.sess != null && t.canBack) {
            t.sess.goBack();
            return true;
        }
        return true;
    }

    private int dp(int v) {
        return Math.round(v * dens);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFFFFFFF);

        topBar = new LinearLayout(act);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xFFFFFFFF);
        topBar.setPadding(dp(6), dp(4), dp(4), dp(4));

        urlBox = new EditText(act);
        urlBox.setSingleLine(true);
        urlBox.setHint("URL / Search");
        urlBox.setTextSize(14);
        urlBox.setTextColor(0xFF000000);
        urlBox.setHintTextColor(0xFF888888);
        urlBox.setBackgroundColor(0xFFF3F3F3);
        urlBox.setPadding(dp(8), dp(6), dp(8), dp(6));
        urlBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlBox.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlBox.setSelectAllOnFocus(true);
        urlBox.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE
                || id == EditorInfo.IME_ACTION_SEARCH
                || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                submitUrl(urlBox.getText().toString().trim());
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, dp(34), 1f);
        topBar.addView(urlBox, ulp);

        siteBtn = makeBtn("0", 30);
        siteBtn.setTextSize(11);
        siteBtn.setOnClickListener(v -> showSiteDialog());
        topBar.addView(siteBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

        TextView addBtn = makeBtn("+", 32);
        addBtn.setTextSize(18);
        addBtn.setOnClickListener(v -> {
            openNewTab("", true);
            urlBox.requestFocus();
            showKb(urlBox);
        });
        topBar.addView(addBtn, new LinearLayout.LayoutParams(dp(32), dp(34)));

        tabBtn = new TextView(act);
        tabBtn.setText("1");
        tabBtn.setTextSize(12);
        tabBtn.setTextColor(0xFF000000);
        tabBtn.setGravity(Gravity.CENTER);
        GradientDrawable box = new GradientDrawable();
        box.setColor(0xFFFFFFFF);
        box.setStroke(dp(1) + 1, 0xFF000000);
        box.setCornerRadius(dp(4));
        tabBtn.setBackground(box);
        tabBtn.setOnClickListener(v -> showTabsDialog());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(24), dp(24));
        tlp.setMargins(dp(4), 0, dp(4), 0);
        topBar.addView(tabBtn, tlp);

        TextView menuBtn = makeBtn("\u22EE", 30);
        menuBtn.setTextSize(18);
        menuBtn.setOnClickListener(v -> showMenu());
        topBar.addView(menuBtn, new LinearLayout.LayoutParams(dp(30), dp(34)));

        root.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));

        FrameLayout pWrap = new FrameLayout(act);
        pWrap.setBackgroundColor(0xFFE0E0E0);
        progBar = new View(act);
        progBar.setBackgroundColor(0xFF000000);
        progBar.setVisibility(View.GONE);
        progBar.setPivotX(0f);
        pWrap.addView(progBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(pWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        findBar = new LinearLayout(act);
        findBar.setOrientation(LinearLayout.HORIZONTAL);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setBackgroundColor(0xFFF8F8F8);
        findBar.setPadding(dp(6), dp(2), dp(6), dp(2));
        findBar.setVisibility(View.GONE);

        findBox = new EditText(act);
        findBox.setSingleLine(true);
        findBox.setHint("Find in page");
        findBox.setTextSize(13);
        findBox.setTextColor(0xFF000000);
        findBox.setBackgroundColor(0xFFFFFFFF);
        findBox.setPadding(dp(6), dp(4), dp(6), dp(4));
        findBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        findBox.setOnEditorActionListener((v, id, ev) -> {
            doFind(false);
            return true;
        });
        findBar.addView(findBox, new LinearLayout.LayoutParams(0, dp(32), 1f));

        TextView fPrev = makeBtn("<", 34);
        fPrev.setOnClickListener(v -> doFind(true));
        findBar.addView(fPrev, new LinearLayout.LayoutParams(dp(34), dp(32)));

        TextView fNext = makeBtn(">", 34);
        fNext.setOnClickListener(v -> doFind(false));
        findBar.addView(fNext, new LinearLayout.LayoutParams(dp(34), dp(32)));

        TextView fClose = makeBtn("\u00D7", 34);
        fClose.setOnClickListener(v -> closeFind());
        findBar.addView(fClose, new LinearLayout.LayoutParams(dp(34), dp(32)));

        root.addView(findBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        gv = new GeckoView(act);
        gv.setBackgroundColor(0xFFFFFFFF);
        root.addView(gv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        act.setContentView(root);
    }

    private TextView makeBtn(String txt, int minW) {
        TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setTextColor(0xFF000000);
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER);
        tv.setMinWidth(dp(minW));
        tv.setPadding(dp(4), 0, dp(4), 0);
        return tv;
    }

    private void showKb(View v) {
        InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideKb() {
        View v = act.getCurrentFocus();
        if (v != null) {
            v.clearFocus();
            InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        }
    }

    private void applySysUi() {
        View dv = act.getWindow().getDecorView();
        if (isFull) {
            dv.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } else {
            dv.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    private Tab curTab() {
        return (cur >= 0 && cur < tabs.size()) ? tabs.get(cur) : null;
    }

    private void submitUrl(String raw) {
        hideKb();
        if (raw.isEmpty()) return;
        String url = normalizeInput(raw);
        Tab t = curTab();
        if (t == null) {
            openNewTab(url, true);
            return;
        }
        String h = hostOf(url);
        boolean wantPriv = (getFlags(h) == 0);
        boolean wantDesk = isDesktop(h);
        t.url = url;
        t.title = h.isEmpty() ? url : h;
        saveTabs();
        if (t.sess == null || t.priv != wantPriv) {
            recreateSession(t, wantPriv, wantDesk, url);
        } else {
            if (t.desktop != wantDesk) applyDesktop(t, wantDesk);
            t.sess.loadUri(url);
        }
        updateHeader();
    }

    private String normalizeInput(String s) {
        String low = s.toLowerCase(Locale.US);
        if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("about:")) return s;
        if (!s.contains(" ") && s.contains(".")) return "https://" + s;
        try {
            return "https://www.google.com/search?q=" + URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return "https://www.google.com/search?q=" + s.replace(" ", "+");
        }
    }

    private String extractIntentUrl(Intent i) {
        if (i == null) return null;
        String a = i.getAction();
        if (Intent.ACTION_VIEW.equals(a) && i.getDataString() != null) {
            String u = i.getDataString();
            if (isWeb(u)) return u;
        } else if (Intent.ACTION_SEND.equals(a)) {
            String txt = i.getStringExtra(Intent.EXTRA_TEXT);
            if (txt != null && !txt.trim().isEmpty()) {
                for (String p : txt.trim().split("\\s+")) {
                    if (isWeb(p)) return p;
                }
                return normalizeInput(txt.trim());
            }
        }
        return null;
    }

    private boolean isWeb(String u) {
        if (u == null) return false;
        String l = u.toLowerCase(Locale.US);
        return l.startsWith("http://") || l.startsWith("https://");
    }

    private String hostOf(String url) {
        if (url == null || url.isEmpty()) return "";
        try {
            String h = Uri.parse(url).getHost();
            if (h == null) return "";
            h = h.toLowerCase(Locale.US);
            if (h.startsWith("www.")) h = h.substring(4);
            else if (h.startsWith("m.")) h = h.substring(2);
            return h;
        } catch (Exception e) {
            return "";
        }
    }

    private boolean isAuthHost(String h) {
        return h.equals("accounts.google.com")
            || h.equals("accounts.youtube.com")
            || h.equals("myaccount.google.com")
            || h.equals("ogs.google.com")
            || h.equals("login.microsoftonline.com")
            || h.equals("appleid.apple.com");
    }

    private int getFlags(String h) {
        if (h == null || h.isEmpty()) return 0;
        int f = sp.getInt("s_" + h, 0);
        if (f != 0) return f;
        if (isAuthHost(h) && hasGoogleSaved()) return F_LOGIN;
        return 0;
    }

    private boolean hasGoogleSaved() {
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            String k = e.getKey();
            if (k.startsWith("s_") && (e.getValue() instanceof Integer) && ((Integer) e.getValue()) != 0) {
                String h = k.substring(2);
                if (h.endsWith("google.com") || h.endsWith("youtube.com")) return true;
            }
        }
        return false;
    }

    private boolean anyCacheEnabled() {
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            if (e.getKey().startsWith("s_") && (e.getValue() instanceof Integer)) {
                if ((((Integer) e.getValue()) & F_CACHE) != 0) return true;
            }
        }
        return false;
    }

    private void setFlags(String h, int f) {
        if (h == null || h.isEmpty()) return;
        SharedPreferences.Editor ed = sp.edit();
        if (f == 0) {
            ed.remove("s_" + h);
            ed.remove("m_" + h);
        } else {
            ed.putInt("s_" + h, f);
        }
        ed.apply();
    }

    private boolean isDesktop(String h) {
        return h != null && !h.isEmpty() && sp.getBoolean("d_" + h, false);
    }

    private void setDesktop(String h, boolean on) {
        if (h == null || h.isEmpty()) return;
        SharedPreferences.Editor ed = sp.edit();
        if (on) ed.putBoolean("d_" + h, true);
        else ed.remove("d_" + h);
        ed.apply();
    }

    private void openNewTab(String url, boolean switchTo) {
        Tab t = new Tab();
        t.url = url == null ? "" : url;
        String h = hostOf(t.url);
        t.title = h.isEmpty() ? "New Tab" : h;
        t.priv = (getFlags(h) == 0);
        t.desktop = isDesktop(h);
        tabs.add(t);
        saveTabs();
        if (switchTo) selectTab(tabs.size() - 1, true);
        else updateHeader();
    }

    private void selectTab(int idx, boolean loadIfNeeded) {
        if (idx < 0 || idx >= tabs.size()) return;
        Tab old = curTab();
        if (old != null && old.sess != null) {
            old.sess.setFocused(false);
            old.sess.setActive(false);
        }
        cur = idx;
        Tab t = tabs.get(cur);
        t.used = System.currentTimeMillis();
        saveTabs();
        gv.releaseSession();
        if (t.sess == null && loadIfNeeded && !t.url.isEmpty()) {
            String h = hostOf(t.url);
            t.priv = (getFlags(h) == 0);
            t.desktop = isDesktop(h);
            t.sess = createSession(t);
            t.sess.open(rt);
            if (t.state != null) t.sess.restoreState(t.state);
            else if (!t.url.isEmpty()) t.sess.loadUri(t.url);
            enforceTabLimit();
        }
        if (t.sess != null) {
            gv.setSession(t.sess);
            t.sess.setActive(true);
            t.sess.setFocused(true);
        }
        if (!isFull) topBar.setVisibility(View.VISIBLE);
        updateHeader();
    }

    private void recreateSession(Tab t, boolean priv, boolean desk, String urlToLoad) {
        if (t == curTab()) gv.releaseSession();
        if (t.sess != null) {
            t.sess.close();
            t.sess = null;
        }
        if (t.priv != priv) t.state = null;
        t.priv = priv;
        t.desktop = desk;
        t.canBack = false;
        t.used = System.currentTimeMillis();
        t.sess = createSession(t);
        t.sess.open(rt);
        if (t == curTab()) {
            gv.setSession(t.sess);
            t.sess.setActive(true);
            t.sess.setFocused(true);
        }
        if (urlToLoad != null && !urlToLoad.isEmpty()) {
            t.state = null;
            t.sess.loadUri(urlToLoad);
        }
        enforceTabLimit();
    }

    private void applyDesktop(Tab t, boolean on) {
        t.desktop = on;
        if (t.sess != null) {
            t.sess.getSettings().setUserAgentMode(
                on ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
            t.sess.getSettings().setViewportMode(
                on ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
        }
    }

    private void closeTab(int idx) {
        if (idx < 0 || idx >= tabs.size()) return;
        Tab t = tabs.remove(idx);
        boolean wasCur = (idx == cur);
        if (wasCur) gv.releaseSession();
        if (t.sess != null) {
            t.sess.close();
            t.sess = null;
        }
        cleanupForHost(t.url, t.priv);
        if (tabs.isEmpty()) {
            cur = -1;
            openNewTab("", true);
            return;
        }
        if (wasCur) {
            selectTab(Math.min(idx, tabs.size() - 1), true);
        } else {
            if (idx < cur) cur--;
            saveTabs();
            updateHeader();
        }
    }

    private void cleanupForHost(String url, boolean wasPriv) {
        if (rt == null) return;
        StorageController sc = rt.getStorageController();
        String h = hostOf(url);
        if (!wasPriv && !h.isEmpty()) {
            int f = getFlags(h);
            long cf = 0;
            if ((f & F_LOGIN) == 0) cf |= StorageController.ClearFlags.COOKIES | StorageController.ClearFlags.AUTH_SESSIONS;
            if ((f & F_DATA) == 0) cf |= StorageController.ClearFlags.DOM_STORAGES;
            if ((f & F_CACHE) == 0) cf |= StorageController.ClearFlags.ALL_CACHES;
            if (cf != 0) sc.clearDataFromHost(h, cf);
        }
        if (!anyCacheEnabled()) {
            sc.clearData(StorageController.ClearFlags.ALL_CACHES);
            deleteChildren(act.getCacheDir());
        } else if (dirSize(act.getCacheDir()) > CACHE_CAP) {
            sc.clearData(StorageController.ClearFlags.ALL_CACHES);
            deleteChildren(act.getCacheDir());
        }
    }

    private GeckoSession createSession(final Tab t) {
        GeckoSessionSettings s = new GeckoSessionSettings.Builder()
            .usePrivateMode(t.priv)
            .useTrackingProtection(false)
            .suspendMediaWhenInactive(!bgPlay)
            .userAgentMode(t.desktop ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP : GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(t.desktop ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .build();
        GeckoSession gs = new GeckoSession(s);
        gs.setPriorityHint(GeckoSession.PRIORITY_HIGH);

        gs.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            private void onLoc(String url) {
                if (url == null || url.equals("about:blank")) return;
                t.url = url;
                t.lastScrollY = 0;
                if (t == curTab() && !isFull) topBar.setVisibility(View.VISIBLE);
                String h = hostOf(url);
                boolean wantDesk = isDesktop(h);
                if (t.desktop != wantDesk) applyDesktop(t, wantDesk);
                saveTabs();
                if (t == curTab()) updateHeader();
            }

            public void onLocationChange(GeckoSession s, String url, List<GeckoSession.PermissionDelegate.ContentPermission> p, Boolean g) {
                onLoc(url);
            }

            public void onLocationChange(GeckoSession s, String url, List<GeckoSession.PermissionDelegate.ContentPermission> p) {
                onLoc(url);
            }

            @Override
            public void onCanGoBack(GeckoSession s, boolean can) {
                t.canBack = can;
            }

            @Override
            public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest req) {
                String u = req.uri;
                if (u == null) return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                String low = u.toLowerCase(Locale.US);
                if (!low.startsWith("http://") && !low.startsWith("https://")
                    && !low.startsWith("about:") && !low.startsWith("blob:")
                    && !low.startsWith("data:") && !low.startsWith("javascript:")) {
                    String label = u.length() > 80 ? u.substring(0, 80) + "..." : u;
                    ui.post(() -> new AlertDialog.Builder(act)
                        .setTitle("Open external app?")
                        .setMessage(label)
                        .setPositiveButton("Open", (d, w) -> {
                            try {
                                Intent ex = low.startsWith("intent:") ? Intent.parseUri(u, Intent.URI_INTENT_SCHEME) : new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                                ex.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                act.startActivity(ex);
                            } catch (Exception ignored) {
                                Toast.makeText(act, "No app found", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show());
                    return GeckoResult.fromValue(AllowOrDeny.DENY);
                }
                if (req.target == TARGET_WINDOW_CURRENT && t.priv && isWeb(u) && getFlags(hostOf(u)) != 0) {
                    ui.post(() -> recreateSession(t, false, isDesktop(hostOf(u)), u));
                    return GeckoResult.fromValue(AllowOrDeny.DENY);
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW);
            }

            @Override
            public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                if (t.sess != null) {
                    t.sess.setFocused(false);
                    t.sess.setActive(false);
                }
                Tab nt = new Tab();
                nt.url = uri == null ? "" : uri;
                String h = hostOf(nt.url);
                nt.title = h.isEmpty() ? "New Tab" : h;
                nt.priv = (getFlags(h) == 0) && !(!t.priv && isAuthHost(h));
                nt.desktop = isDesktop(h);
                nt.used = System.currentTimeMillis();
                nt.sess = createSession(nt);
                tabs.add(nt);
                cur = tabs.size() - 1;
                gv.releaseSession();
                gv.setSession(nt.sess);
                nt.sess.setActive(true);
                nt.sess.setFocused(true);
                enforceTabLimit();
                saveTabs();
                updateHeader();
                return GeckoResult.fromValue(nt.sess);
            }
                @Override
            public GeckoResult<String> onLoadError(GeckoSession s, String uri, WebRequestError err) {
                String msg = (err != null) ? ("Error " + err.code) : "Page load failed";
                String safe = (uri == null) ? "" : uri.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
                String html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
                    + "<body style='font-family:sans-serif;padding:24px;color:#222'>"
                    + "<h3>Cannot load page</h3><p style='color:#666'>" + msg + "</p>"
                    + "<p style='word-break:break-all;font-size:13px;color:#555'>" + safe + "</p>"
                    + "<button onclick='location.reload()' style='padding:10px 18px;font-size:14px'>Retry</button>"
                    + "</body></html>";
                try {
                    return GeckoResult.fromValue("data:text/html;charset=utf-8," + URLEncoder.encode(html, "UTF-8").replace("+", "%20"));
                } catch (Exception e) {
                    return GeckoResult.fromValue(null);
                }
            }
        });

        gs.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override
            public void onProgressChange(GeckoSession s, int p) {
                if (t != curTab() || isFull) return;
                if (p <= 0 || p >= 100) {
                    progBar.setVisibility(View.GONE);
                } else {
                    progBar.setVisibility(View.VISIBLE);
                    progBar.setScaleX(p / 100f);
                }
            }
            @Override
            public void onSessionStateChange(GeckoSession s, GeckoSession.SessionState st) {
                t.state = st;
            }
        });
        gs.setScrollDelegate(new GeckoSession.ScrollDelegate() {
            @Override
            public void onScrollChanged(GeckoSession s, int scrollX, int scrollY) {
                if (t != curTab() || isFull || urlBox.hasFocus() || findBar.getVisibility() == View.VISIBLE) {
                    t.lastScrollY = scrollY;
                    return;
                }
                int dy = scrollY - t.lastScrollY;
                long now = System.currentTimeMillis();
                if (scrollY <= dp(12)) {
                    if (topBar.getVisibility() != View.VISIBLE) {
                        topBar.setVisibility(View.VISIBLE);
                        t.lastBarToggle = now;
                    }
                    t.lastScrollY = scrollY;
                } else if (dy > dp(72) && now - t.lastBarToggle > 350) {
                    if (topBar.getVisibility() != View.GONE) {
                        topBar.setVisibility(View.GONE);
                        t.lastBarToggle = now;
                    }
                    t.lastScrollY = scrollY;
                } else if (dy < -dp(56) && now - t.lastBarToggle > 350) {
                    if (topBar.getVisibility() != View.VISIBLE) {
                        topBar.setVisibility(View.VISIBLE);
                        t.lastBarToggle = now;
                    }
                    t.lastScrollY = scrollY;
                }
            }
        });

        gs.setMediaSessionDelegate(new MediaSession.Delegate() {
            @Override
            public void onActivated(GeckoSession s, MediaSession ms) {
                activeMs = ms;
                mediaTitle = (t.title != null && !t.title.isEmpty()) ? t.title : "Media";
            }

            @Override
            public void onDeactivated(GeckoSession s, MediaSession ms) {
                if (activeMs == ms) {
                    activeMs = null;
                    mediaPlaying = false;
                    userPaused = false;
                    stopMediaService();
                }
            }

            @Override
            public void onMetadata(GeckoSession s, MediaSession ms, MediaSession.Metadata meta) {
                if (meta != null && meta.title != null && !meta.title.isEmpty()) {
                    mediaTitle = meta.title;
                    if (mediaSvcOn) updateMediaNotif();
                }
            }

            @Override
            public void onPlay(GeckoSession s, MediaSession ms) {
                activeMs = ms;
                mediaPlaying = true;
                userPaused = false;
                if (bgPlay) startMediaService();
                else if (mediaSvcOn) updateMediaNotif();
            }

            @Override
            public void onPause(GeckoSession s, MediaSession ms) {
                if (activeMs == ms) {
                    if (bgPlay && appInBg && !userPaused && bgRetries < 3 && (System.currentTimeMillis() - bgAt < 5000)) {
                        bgRetries++;
                        ui.postDelayed(() -> {
                            if (bgPlay && appInBg && !userPaused && activeMs != null) activeMs.play();
                        }, 300);
                        return;
                    }
                    mediaPlaying = false;
                    if (mediaSvcOn) updateMediaNotif();
                }
            }

            @Override
            public void onStop(GeckoSession s, MediaSession ms) {
                if (activeMs == ms) {
                    mediaPlaying = false;
                    userPaused = false;
                    stopMediaService();
                }
            }
        });

        gs.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override
            public void onTitleChange(GeckoSession s, String title) {
                if (title != null && !title.isEmpty()) t.title = title;
            }

            @Override
            public void onFullScreen(GeckoSession s, boolean full) {
                if (t != curTab()) return;
                isFull = full;
                topBar.setVisibility(full ? View.GONE : View.VISIBLE);
                if (full) {
                    findBar.setVisibility(View.GONE);
                    progBar.setVisibility(View.GONE);
                }
                applySysUi();
            }

            @Override
            public void onExternalResponse(GeckoSession s, WebResponse r) {
                if (r == null) return;
                String name = guessFilename(r.uri, r.headers);
                long len = -1;
                if (r.headers != null) {
                    for (Map.Entry<String, String> e : r.headers.entrySet()) {
                        if ("content-length".equalsIgnoreCase(e.getKey())) {
                            try { len = Long.parseLong(e.getValue().trim()); } catch (Exception ignored) {}
                        }
                    }
                }
                enqueueDownload(new DlTask(r.uri, name, len, r.body));
            }

            @Override
            public void onContextMenu(GeckoSession s, int x, int y, ContextElement el) {
                if (el == null) return;
                List<String> items = new ArrayList<>();
                List<Runnable> acts = new ArrayList<>();
                if (el.linkUri != null && !el.linkUri.isEmpty()) {
                    items.add("Open in new tab");
                    acts.add(() -> openNewTab(el.linkUri, false));
                    items.add("Copy link");
                    acts.add(() -> copyText(el.linkUri));
                    items.add("Download link");
                    acts.add(() -> downloadWithCookies(el.linkUri, t.priv));
                }
                if (el.srcUri != null && !el.srcUri.isEmpty()) {
                    items.add("Download media");
                    acts.add(() -> downloadWithCookies(el.srcUri, t.priv));
                    items.add("Copy media link");
                    acts.add(() -> copyText(el.srcUri));
                }
                if (items.isEmpty()) return;
                new AlertDialog.Builder(act)
                    .setItems(items.toArray(new String[0]), (d, w) -> acts.get(w).run())
                    .show();
            }

            @Override
            public void onCloseRequest(GeckoSession s) {
                int idx = tabs.indexOf(t);
                if (idx >= 0) closeTab(idx);
            }

            @Override
            public void onCrash(GeckoSession s) {
                handleProcLoss(t);
            }

            @Override
            public void onKill(GeckoSession s) {
                handleProcLoss(t);
            }
        });

        gs.setPromptDelegate(new GeckoSession.PromptDelegate() {
            @Override
            public GeckoResult<PromptResponse> onAlertPrompt(GeckoSession s, AlertPrompt p) {
                GeckoResult<PromptResponse> r = new GeckoResult<>();
                new AlertDialog.Builder(act)
                    .setTitle(p.title)
                    .setMessage(p.message)
                    .setPositiveButton("OK", (d, w) -> r.complete(p.dismiss()))
                    .setOnCancelListener(d -> r.complete(p.dismiss()))
                    .show();
                return r;
            }

            @Override
            public GeckoResult<PromptResponse> onButtonPrompt(GeckoSession s, ButtonPrompt p) {
                GeckoResult<PromptResponse> r = new GeckoResult<>();
                new AlertDialog.Builder(act)
                    .setTitle(p.title)
                    .setMessage(p.message)
                    .setPositiveButton("OK", (d, w) -> r.complete(p.confirm(ButtonPrompt.Type.POSITIVE)))
                    .setNegativeButton("Cancel", (d, w) -> r.complete(p.confirm(ButtonPrompt.Type.NEGATIVE)))
                    .setOnCancelListener(d -> r.complete(p.dismiss()))
                    .show();
                return r;
            }

            @Override
            public GeckoResult<PromptResponse> onTextPrompt(GeckoSession s, TextPrompt p) {
                GeckoResult<PromptResponse> r = new GeckoResult<>();
                EditText et = new EditText(act);
                if (p.defaultValue != null) et.setText(p.defaultValue);
                new AlertDialog.Builder(act)
                    .setTitle(p.title)
                    .setMessage(p.message)
                    .setView(et)
                    .setPositiveButton("OK", (d, w) -> r.complete(p.confirm(et.getText().toString())))
                    .setNegativeButton("Cancel", (d, w) -> r.complete(p.dismiss()))
                    .setOnCancelListener(d -> r.complete(p.dismiss()))
                    .show();
                return r;
            }

            @Override
            public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession s, BeforeUnloadPrompt p) {
                GeckoResult<PromptResponse> r = new GeckoResult<>();
                new AlertDialog.Builder(act)
                    .setMessage("Leave page?")
                    .setPositiveButton("Leave", (d, w) -> r.complete(p.confirm(AllowOrDeny.ALLOW)))
                    .setNegativeButton("Stay", (d, w) -> r.complete(p.confirm(AllowOrDeny.DENY)))
                    .setOnCancelListener(d -> r.complete(p.confirm(AllowOrDeny.DENY)))
                    .show();
                return r;
            }

            @Override
            public GeckoResult<PromptResponse> onChoicePrompt(GeckoSession s, ChoicePrompt p) {
                GeckoResult<PromptResponse> r = new GeckoResult<>();
                List<ChoicePrompt.Choice> flat = new ArrayList<>();
                flattenChoices(p.choices, flat);
                String[] labels = new String[flat.size()];
                boolean[] sel = new boolean[flat.size()];
                for (int i = 0; i < flat.size(); i++) {
                    labels[i] = flat.get(i).label == null ? "" : flat.get(i).label;
                    sel[i] = flat.get(i).selected;
                }
                AlertDialog.Builder b = new AlertDialog.Builder(act).setTitle(p.title);
                if (p.type == ChoicePrompt.Type.MULTIPLE) {
                    b.setMultiChoiceItems(labels, sel, (d, w, ch) -> sel[w] = ch)
                     .setPositiveButton("OK", (d, w) -> {
                         List<String> ids = new ArrayList<>();
                         for (int i = 0; i < flat.size(); i++) if (sel[i]) ids.add(flat.get(i).id);
                         r.complete(p.confirm(ids.toArray(new String[0])));
                     })
                     .setNegativeButton("Cancel", (d, w) -> r.complete(p.dismiss()));
                } else {
                    b.setItems(labels, (d, w) -> r.complete(p.confirm(flat.get(w))));
                }
                b.setOnCancelListener(d -> r.complete(p.dismiss())).show();
                return r;
            }

            @Override
            public GeckoResult<PromptResponse> onFilePrompt(GeckoSession s, FilePrompt p) {
                if (fileRes != null && filePrompt != null) fileRes.complete(filePrompt.dismiss());
                fileRes = new GeckoResult<>();
                filePrompt = p;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                if (p.mimeTypes != null && p.mimeTypes.length == 1 && !p.mimeTypes[0].isEmpty()) {
                    i.setType(p.mimeTypes[0]);
                } else if (p.mimeTypes != null && p.mimeTypes.length > 1) {
                    i.putExtra(Intent.EXTRA_MIME_TYPES, p.mimeTypes);
                }
                if (p.type == FilePrompt.Type.MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    act.startActivityForResult(Intent.createChooser(i, "Select file"), REQ_FILE);
                } catch (Exception e) {
                    fileRes.complete(p.dismiss());
                    fileRes = null;
                    filePrompt = null;
                }
                return fileRes;
            }
            @Override
            public GeckoResult<PromptResponse> onAuthPrompt(GeckoSession s, AuthPrompt p) {
                GeckoResult<PromptResponse> r = new GeckoResult<>();
                LinearLayout box = new LinearLayout(act);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(dp(16), dp(8), dp(16), dp(8));
                EditText user = new EditText(act);
                user.setHint("Username");
                if (p.authOptions != null && p.authOptions.username != null) user.setText(p.authOptions.username);
                EditText pass = new EditText(act);
                pass.setHint("Password");
                pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                if (p.authOptions != null && p.authOptions.password != null) pass.setText(p.authOptions.password);
                boolean onlyPass = p.authOptions != null && (p.authOptions.flags & AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0;
                if (!onlyPass) box.addView(user);
                box.addView(pass);
                new AlertDialog.Builder(act)
                    .setTitle(p.title != null ? p.title : "Sign in")
                    .setMessage(p.message)
                    .setView(box)
                    .setPositiveButton("Sign in", (d, w) -> {
                        if (onlyPass) r.complete(p.confirm(pass.getText().toString()));
                        else r.complete(p.confirm(user.getText().toString(), pass.getText().toString()));
                    })
                    .setNegativeButton("Cancel", (d, w) -> r.complete(p.dismiss()))
                    .setOnCancelListener(d -> r.complete(p.dismiss()))
                    .show();
                return r;
            }
        });

        gs.setPermissionDelegate(new GeckoSession.PermissionDelegate() {
            @Override
            public void onAndroidPermissionsRequest(GeckoSession s, String[] perms, Callback cb) {
                permCb = cb;
                act.requestPermissions(perms, REQ_PERM);
            }

            @Override
            public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission perm) {
                int p = perm.permission;
                if (p == PERMISSION_AUTOPLAY_AUDIBLE || p == PERMISSION_AUTOPLAY_INAUDIBLE
                    || p == PERMISSION_MEDIA_KEY_SYSTEM_ACCESS || p == PERMISSION_STORAGE_ACCESS) {
                    return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                }
                if (p == PERMISSION_PERSISTENT_STORAGE) {
                    int f = t.priv ? 0 : getFlags(hostOf(perm.uri));
                    return GeckoResult.fromValue((f & F_DATA) != 0 ? ContentPermission.VALUE_ALLOW : ContentPermission.VALUE_DENY);
                }
                if (p == PERMISSION_GEOLOCATION) {
                    String h = hostOf(perm.uri);
                    int saved = (h.isEmpty() || t.priv) ? 0 : sp.getInt("m_" + h, 0);
                    if ((saved & 4) != 0) {
                        return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                    }
                    GeckoResult<Integer> r = new GeckoResult<>();
                    new AlertDialog.Builder(act)
                        .setMessage("Allow location for " + h + "?")
                        .setPositiveButton("Allow", (d, w) -> {
                            if (!t.priv && !h.isEmpty()) sp.edit().putInt("m_" + h, saved | 4).apply();
                            r.complete(ContentPermission.VALUE_ALLOW);
                        })
                        .setNegativeButton("Deny", (d, w) -> r.complete(ContentPermission.VALUE_DENY))
                        .setOnCancelListener(d -> r.complete(ContentPermission.VALUE_DENY))
                        .show();
                    return r;
                }
                return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
            }

            @Override
            public void onMediaPermissionRequest(GeckoSession s, String uri, MediaSource[] v, MediaSource[] a, MediaCallback cb) {
                String h = hostOf(uri);
                int need = ((v != null && v.length > 0) ? 1 : 0) | ((a != null && a.length > 0) ? 2 : 0);
                int saved = (h.isEmpty() || t.priv) ? 0 : sp.getInt("m_" + h, 0);
                if (need != 0 && (saved & need) == need) {
                    cb.grant(v != null && v.length > 0 ? v[0] : null, a != null && a.length > 0 ? a[0] : null);
                    return;
                }
                String what = (v != null && v.length > 0 && a != null && a.length > 0) ? "Camera & Mic"
                    : (v != null && v.length > 0) ? "Camera" : "Mic";
                new AlertDialog.Builder(act)
                    .setMessage("Allow " + what + " for " + h + "?")
                    .setPositiveButton("Allow", (d, w) -> {
                        if (!t.priv && !h.isEmpty()) sp.edit().putInt("m_" + h, saved | need).apply();
                        cb.grant(v != null && v.length > 0 ? v[0] : null, a != null && a.length > 0 ? a[0] : null);
                    })
                    .setNegativeButton("Deny", (d, w) -> cb.reject())
                    .setOnCancelListener(d -> cb.reject())
                    .show();
            }
        });

        return gs;
    }

    private void flattenChoices(GeckoSession.PromptDelegate.ChoicePrompt.Choice[] arr, List<GeckoSession.PromptDelegate.ChoicePrompt.Choice> out) {
        if (arr == null) return;
        for (GeckoSession.PromptDelegate.ChoicePrompt.Choice c : arr) {
            if (c.items != null && c.items.length > 0) flattenChoices(c.items, out);
            else out.add(c);
        }
    }

    private void updateHeader() {
        Tab t = curTab();
        String u = (t == null) ? "" : t.url;
        if (!urlBox.hasFocus()) urlBox.setText(u);
        tabBtn.setText(String.valueOf(tabs.size()));
        int f = getFlags(hostOf(u));
        StringBuilder sb = new StringBuilder();
        if ((f & F_LOGIN) != 0) sb.append("L");
        if ((f & F_DATA) != 0) sb.append("D");
        if ((f & F_CACHE) != 0) sb.append("C");
        siteBtn.setText(sb.length() == 0 ? "0" : sb.toString());
        siteBtn.setTextColor(sb.length() == 0 ? 0xFF777777 : 0xFF000000);
    }

    private void showSiteDialog() {
        Tab t = curTab();
        String h = (t == null) ? "" : hostOf(t.url);
        if (h.isEmpty()) {
            Toast.makeText(act, "Open a website first", Toast.LENGTH_SHORT).show();
            return;
        }
        int curF = sp.getInt("s_" + h, 0);
        boolean[] ch = new boolean[] {
            (curF & F_LOGIN) != 0,
            (curF & F_DATA) != 0,
            (curF & F_CACHE) != 0
        };
        String[] labels = new String[] {
            "Logins (Cookies & 2FA)",
            "Site Data (Local / Offline)",
            "Cache (150MB auto-cap)"
        };
        new AlertDialog.Builder(act)
            .setTitle(h)
            .setMultiChoiceItems(labels, ch, (d, w, isCh) -> ch[w] = isCh)
            .setPositiveButton("Apply", (d, w) -> {
                int nf = (ch[0] ? F_LOGIN : 0) | (ch[1] ? F_DATA : 0) | (ch[2] ? F_CACHE : 0);
                setFlags(h, nf);
                boolean wantPriv = (nf == 0);
                if (t.priv != wantPriv) recreateSession(t, wantPriv, t.desktop, t.url);
                if (rt != null && curF != 0) {
                    long cf = 0;
                    if (!ch[0]) cf |= StorageController.ClearFlags.COOKIES | StorageController.ClearFlags.AUTH_SESSIONS;
                    if (!ch[1]) cf |= StorageController.ClearFlags.DOM_STORAGES;
                    if (!ch[2]) cf |= StorageController.ClearFlags.ALL_CACHES;
                    if (cf != 0) rt.getStorageController().clearDataFromHost(h, cf);
                    if (!anyCacheEnabled()) {
                        rt.getStorageController().clearData(StorageController.ClearFlags.ALL_CACHES);
                        deleteChildren(act.getCacheDir());
                    }
                }
                updateHeader();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showTabsDialog() {
        ScrollView sv = new ScrollView(act);
        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackgroundColor(0xFFFFFFFF);
        list.setPadding(dp(8), dp(8), dp(8), dp(8));

        AlertDialog dlg = new AlertDialog.Builder(act).setTitle("Tabs (" + tabs.size() + ")").setView(sv).create();
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            Tab t = tabs.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(i == cur ? 0xFFEEEEEE : 0xFFFFFFFF);
            row.setPadding(dp(8), dp(8), dp(4), dp(8));

            TextView tv = new TextView(act);
            String label = (t.title == null || t.title.isEmpty() ? "New Tab" : t.title)
                + (t.url.isEmpty() ? "" : "\n" + t.url);
            tv.setText(label);
            tv.setTextSize(13);
            tv.setTextColor(0xFF000000);
            tv.setMaxLines(2);
            tv.setOnClickListener(v -> {
                dlg.dismiss();
                selectTab(idx, true);
            });
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView x = makeBtn("\u00D7", 36);
            x.setTextSize(18);
            x.setOnClickListener(v -> {
                dlg.dismiss();
                closeTab(idx);
            });
            row.addView(x, new LinearLayout.LayoutParams(dp(36), dp(36)));
            list.addView(row);
        }
        sv.addView(list);
        dlg.show();
    }

    private void showMenu() {
        Tab t = curTab();
        String h = (t == null) ? "" : hostOf(t.url);
        boolean desk = (t != null && t.desktop);
        String[] items = new String[] {
            "Desktop site: " + (desk ? "ON" : "OFF"),
            "Background play: " + (bgPlay ? "ON" : "OFF"),
            "PiP mini-player",
            "Downloads",
            "Find in page",
            "Translate",
            "Share",
            "Print / Save PDF",
            "Update patch.dex"
        };
        new AlertDialog.Builder(act).setItems(items, (d, w) -> {
            if (w == 0 && t != null) {
                boolean nd = !t.desktop;
                if (!h.isEmpty()) setDesktop(h, nd);
                applyDesktop(t, nd);
                if (t.sess != null && !t.url.isEmpty()) t.sess.reload();
            } else if (w == 1) {
                bgPlay = !bgPlay;
                sp.edit().putBoolean("bg_play", bgPlay).apply();
                for (Tab tb : tabs) {
                    if (tb.sess != null) tb.sess.getSettings().setSuspendMediaWhenInactive(!bgPlay);
                }
                if (bgPlay && (mediaPlaying || activeMs != null)) startMediaService();
                else if (!bgPlay) stopMediaService();
                Toast.makeText(act, "Background play: " + (bgPlay ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
            } else if (w == 2) {
                enterPip();
            } else if (w == 3) {
                showDownloadsDialog();
            } else if (w == 4) {
                topBar.setVisibility(View.VISIBLE);
                findBar.setVisibility(View.VISIBLE);
                findBox.requestFocus();
                showKb(findBox);
            } else if (w == 5 && t != null && isWeb(t.url) && t.sess != null) {
                try {
                    t.sess.loadUri("https://translate.google.com/translate?sl=auto&tl=en&u="
                        + URLEncoder.encode(t.url, "UTF-8"));
                } catch (Exception ignored) {}
            } else if (w == 6 && t != null && !t.url.isEmpty()) {
                Intent sh = new Intent(Intent.ACTION_SEND);
                sh.setType("text/plain");
                sh.putExtra(Intent.EXTRA_SUBJECT, t.title);
                sh.putExtra(Intent.EXTRA_TEXT, t.url);
                act.startActivity(Intent.createChooser(sh, "Share"));
            } else if (w == 7 && t != null && t.sess != null) {
                printCurrentPage(t);
            } else if (w == 8 && act instanceof A) {
                ((A) act).pickPatch();
            }
        }).show();
    }

    private void doFind(boolean back) {
        Tab t = curTab();
        String q = findBox.getText().toString();
        if (t != null && t.sess != null && !q.isEmpty()) {
            t.sess.getFinder().find(q, back ? GeckoSession.FINDER_FIND_BACKWARDS : 0);
        }
    }

    private void closeFind() {
        findBar.setVisibility(View.GONE);
        findBox.setText("");
        hideKb();
        Tab t = curTab();
        if (t != null && t.sess != null) t.sess.getFinder().clear();
    }

    private void printCurrentPage(Tab t) {
        Toast.makeText(act, "Preparing PDF...", Toast.LENGTH_SHORT).show();
        t.sess.saveAsPdf().accept(is -> {
            if (is == null) return;
            new Thread(() -> {
                File pdf = new File(act.getCacheDir(), "page.pdf");
                try (InputStream in = is; OutputStream out = new FileOutputStream(pdf)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    ui.post(() -> startPrintJob(pdf, t.title));
                } catch (Exception e) {
                    ui.post(() -> Toast.makeText(act, "PDF error: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        }, err -> {
            ui.post(() -> Toast.makeText(act, "PDF failed", Toast.LENGTH_SHORT).show());
        });
    }

    private void startPrintJob(File pdf, String title) {
        PrintManager pm = (PrintManager) act.getSystemService(Context.PRINT_SERVICE);
        if (pm == null) return;
        String job = (title == null || title.isEmpty()) ? "Page" : title;
        pm.print(job, new PrintDocumentAdapter() {
            @Override
            public void onLayout(PrintAttributes oldA, PrintAttributes newA, CancellationSignal cs, LayoutResultCallback cb, Bundle ex) {
                if (cs.isCanceled()) { cb.onLayoutCancelled(); return; }
                cb.onLayoutFinished(new PrintDocumentInfo.Builder(job + ".pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true);
            }

            @Override
            public void onWrite(PageRange[] pages, ParcelFileDescriptor dst, CancellationSignal cs, WriteResultCallback cb) {
                try (InputStream in = new FileInputStream(pdf); OutputStream out = new FileOutputStream(dst.getFileDescriptor())) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    cb.onWriteFinished(new PageRange[] { PageRange.ALL_PAGES });
                } catch (Exception e) {
                    cb.onWriteFailed(e.getMessage());
                }
            }

            @Override
            public void onFinish() {
                pdf.delete();
            }
        }, null);
    }

    private void enqueueDownload(DlTask task) {
        if (act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDl = task;
            act.requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, REQ_DL_PERM);
            return;
        }
        startDownloadService(task);
    }

    private void downloadWithCookies(String uri, boolean priv) {
        if (uri == null || uri.isEmpty()) return;
        if (exec == null) {
            enqueueDownload(new DlTask(uri, guessFilename(uri, null), -1, null));
            return;
        }
        Toast.makeText(act, "Starting download...", Toast.LENGTH_SHORT).show();
        int flags = priv ? GeckoWebExecutor.FETCH_FLAGS_PRIVATE : GeckoWebExecutor.FETCH_FLAGS_NONE;
        exec.fetch(new WebRequest.Builder(uri).build(), flags).accept(r -> {
            if (r != null && r.body != null) {
                long len = -1;
                if (r.headers != null) {
                    for (Map.Entry<String, String> e : r.headers.entrySet()) {
                        if ("content-length".equalsIgnoreCase(e.getKey())) {
                            try { len = Long.parseLong(e.getValue().trim()); } catch (Exception ignored) {}
                        }
                    }
                }
                enqueueDownload(new DlTask(r.uri, guessFilename(r.uri, r.headers), len, r.body));
            } else {
                enqueueDownload(new DlTask(uri, guessFilename(uri, null), -1, null));
            }
        }, err -> {
            enqueueDownload(new DlTask(uri, guessFilename(uri, null), -1, null));
        });
    }

    private void startDownloadService(DlTask task) {
        dlCancel = false;
        dlQ.add(task);
        Toast.makeText(act, "Downloading: " + task.name, Toast.LENGTH_SHORT).show();
        Intent si = new Intent(act, S.class).setAction(ACT_SVC_DL);
        act.startForegroundService(si);
    }

    private void startMediaService() {
        if (act == null) return;
        if (mediaSvcOn && svc != null) {
            updateMediaNotif();
            return;
        }
        mediaSvcOn = true;
        Intent si = new Intent(act, S.class).setAction(ACT_SVC_MEDIA);
        act.startForegroundService(si);
    }

    private void stopMediaService() {
        mediaSvcOn = false;
        releaseWake();
        Service s = svc;
        if (s == null) return;
        NotificationManager nm = (NotificationManager) s.getSystemService(Context.NOTIFICATION_SERVICE);
        if (dlBusy) {
            if (nm != null) nm.cancel(102);
        } else {
            s.stopForeground(true);
            s.stopSelf();
        }
    }

    private void updateMediaNotif() {
        Service s = svc;
        if (s == null || !mediaSvcOn) return;
        NotificationManager nm = (NotificationManager) s.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(102, buildMediaNotif(s));
    }

    private void acquireWake(Context c) {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "m.b:media");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire(4L * 60 * 60 * 1000);
        } catch (Exception ignored) {}
    }

    private void releaseWake() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
    }

    private void sweepProfileDisk(Context c) {
        if (!anyCacheEnabled()) deleteChildren(c.getCacheDir());
        File moz = new File(c.getFilesDir(), "mozilla");
        if (!moz.exists()) return;
        deleteTree(new File(moz, "Crash Reports"));
        deleteTree(new File(moz, "Pending Pings"));
        List<File> dirs = new ArrayList<>();
        dirs.add(moz);
        File[] subs = moz.listFiles();
        if (subs != null) for (File f : subs) if (f.isDirectory()) dirs.add(f);
        String[] junk = new String[] {
            "safebrowsing", "shader-cache", "startupCache",
            "datareporting", "saved-telemetry-pings", "thumbnails",
            "crashes", "minidumps", "jumpListCache", "weave",
            "favicons.sqlite", "favicons.sqlite-wal", "favicons.sqlite-shm"
        };
        for (File p : dirs) {
            for (String j : junk) deleteTree(new File(p, j));
            if (!anyCacheEnabled()) deleteTree(new File(p, "cache2"));
            File st = new File(p, "storage");
            deleteTree(new File(st, "temporary"));
            File def = new File(st, "default");
            File[] sites = def.listFiles();
            if (sites != null) {
                for (File sf : sites) {
                    String h = hostFromStorageDir(sf.getName());
                    if (!h.isEmpty() && (getFlags(h) & F_DATA) == 0) deleteTree(sf);
                }
            }
        }
    }

    private String hostFromStorageDir(String name) {
        int idx = name.indexOf("+++");
        if (idx <= 0) return "";
        String sc = name.substring(0, idx);
        if (!sc.equals("http") && !sc.equals("https")) return "";
        String r = name.substring(idx + 3);
        int cut = r.indexOf('^');
        if (cut >= 0) r = r.substring(0, cut);
        cut = r.indexOf('+');
        if (cut >= 0) r = r.substring(0, cut);
        r = r.toLowerCase(Locale.US);
        if (r.startsWith("www.")) r = r.substring(4);
        else if (r.startsWith("m.")) r = r.substring(2);
        return r;
    }

    private void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] list = f.listFiles();
            if (list != null) for (File x : list) deleteTree(x);
        }
        f.delete();
    }

    @Override
    public int onServiceStart(Service s, Intent i, int f, int id) {
        svc = s;
        NotificationManager nm = (NotificationManager) s.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(new NotificationChannel("mb_dl", "Downloads", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel("mb_media", "Media", NotificationManager.IMPORTANCE_LOW));
        }
        String a = (i != null) ? i.getAction() : ACT_SVC_DL;
        if (ACT_SVC_MEDIA.equals(a)) {
            mediaSvcOn = true;
            acquireWake(s);
            s.startForeground(102, buildMediaNotif(s));
            return Service.START_NOT_STICKY;
        }
        s.startForeground(101, buildNotif(s, "Downloading", "Starting..."));
        if (!dlBusy) {
            dlBusy = true;
            new Thread(() -> runDownloads(s)).start();
        }
        return Service.START_NOT_STICKY;
    }

    @Override
    public void onServiceDestroy(Service s) {
        if (svc == s) svc = null;
        mediaSvcOn = false;
        releaseWake();
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (i == null || i.getAction() == null) return;
        String a = i.getAction();
        if (ACT_DL_CANCEL.equals(a)) {
            dlCancel = true;
            dlQ.clear();
            new Thread(() -> {
                try {
                    InputStream s = activeDlIn;
                    if (s != null) s.close();
                } catch (Exception ignored) {}
            }).start();
        } else if (ACT_M_TOGGLE.equals(a)) {
            ui.post(() -> {
                MediaSession ms = activeMs;
                if (ms != null) {
                    if (mediaPlaying) {
                        userPaused = true;
                        ms.pause();
                    } else {
                        userPaused = false;
                        ms.play();
                    }
                }
            });
        } else if (ACT_M_STOP.equals(a)) {
            ui.post(() -> {
                userPaused = true;
                MediaSession ms = activeMs;
                if (ms != null) ms.stop();
                mediaPlaying = false;
                stopMediaService();
            });
        }
    }

    private Notification buildNotif(Context c, String title, String text) {
        PendingIntent cancelPi = PendingIntent.getBroadcast(
            c, 1, new Intent(c, B.class).setAction(ACT_DL_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, "mb_dl")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "Cancel", cancelPi).build())
            .build();
    }

    private Notification buildMediaNotif(Context c) {
        PendingIntent togPi = PendingIntent.getBroadcast(
            c, 2, new Intent(c, B.class).setAction(ACT_M_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stopPi = PendingIntent.getBroadcast(
            c, 3, new Intent(c, B.class).setAction(ACT_M_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, "mb_media")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(mediaTitle)
            .setContentText(mediaPlaying ? "Playing in background" : "Paused")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, mediaPlaying ? "Pause" : "Play", togPi).build())
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "Stop", stopPi).build())
            .build();
    }

    private void runDownloads(Service s) {
        NotificationManager nm = (NotificationManager) s.getSystemService(Context.NOTIFICATION_SERVICE);
        try {
            DlTask task;
            while (!dlCancel && (task = dlQ.poll()) != null) {
                downloadOne(s, nm, task);
            }
        } finally {
            dlBusy = false;
            activeDlIn = null;
            if (mediaSvcOn) {
                if (nm != null) nm.cancel(101);
            } else {
                s.stopForeground(true);
                s.stopSelf();
            }
        }
    }

    private void downloadOne(Service s, NotificationManager nm, DlTask t) {
        if (dlCancel) return;
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (s.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED || (!dir.exists() && !dir.mkdirs())) {
            dir = s.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        }
        if (dir == null) return;
        File out = uniqueFile(dir, t.name);
        long total = t.total;
        InputStream in = t.body;
        HttpURLConnection conn = null;
        try {
            if (in == null) {
                conn = (HttpURLConnection) new URL(t.url).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                if (total <= 0) total = conn.getContentLengthLong();
                in = conn.getInputStream();
            }
            if (dlCancel) {
                try { in.close(); } catch (Exception ignored) {}
                return;
            }
            activeDlIn = in;
            try (InputStream is = in; OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[16384];
                int n;
                long done = 0;
                long last = 0;
                while (!dlCancel && (n = is.read(buf)) > 0) {
                    os.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - last > 400 && nm != null) {
                        last = now;
                        nm.notify(101, buildNotif(s, out.getName(), fmtProg(done, total)));
                    }
                }
                if (dlCancel) {
                    out.delete();
                    ui.post(() -> Toast.makeText(s.getApplicationContext(), "Canceled: " + t.name, Toast.LENGTH_SHORT).show());
                    return;
                }
                recordDownload(s, out.getName(), out.getAbsolutePath(), fmtSize(done));
                MediaScannerConnection.scanFile(s, new String[] { out.getAbsolutePath() }, null, null);
                ui.post(() -> Toast.makeText(s.getApplicationContext(), "Saved: " + out.getName(), Toast.LENGTH_SHORT).show());
            }
        } catch (Exception e) {
            out.delete();
            String msg = dlCancel ? ("Canceled: " + t.name) : ("Download failed: " + t.name);
            ui.post(() -> Toast.makeText(s.getApplicationContext(), msg, Toast.LENGTH_SHORT).show());
        } finally {
            activeDlIn = null;
            if (conn != null) conn.disconnect();
        }
    }

    private void recordDownload(Context c, String name, String path, String sz) {
        SharedPreferences p = c.getApplicationContext().getSharedPreferences("mb_w", 0);
        String old = p.getString("dls", "");
        String line = name.replace("|", "_") + "|" + path + "|" + sz;
        String[] parts = old.isEmpty() ? new String[0] : old.split("\n");
        StringBuilder sb = new StringBuilder(line);
        for (int i = 0; i < Math.min(parts.length, 49); i++) sb.append('\n').append(parts[i]);
        p.edit().putString("dls", sb.toString()).apply();
    }

    private void showDownloadsDialog() {
        String raw = sp.getString("dls", "");
        if (raw.isEmpty()) {
            Toast.makeText(act, "No downloads yet", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] lines = raw.split("\n");
        String[] labels = new String[lines.length];
        String[] paths = new String[lines.length];
        for (int i = 0; i < lines.length; i++) {
            String[] p = lines[i].split("\\|");
            labels[i] = p.length >= 3 ? (p[0] + " (" + p[2] + ")") : lines[i];
            paths[i] = p.length >= 2 ? p[1] : "";
        }
        new AlertDialog.Builder(act)
            .setTitle("Downloads")
            .setItems(labels, (d, w) -> openFile(paths[w]))
            .setNeutralButton("Clear list", (d, w) -> sp.edit().remove("dls").apply())
            .setNegativeButton("Close", null)
            .show();
    }

    private void openFile(String path) {
        File f = new File(path);
        if (!f.exists()) {
            Toast.makeText(act, "File not found", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Class<?> fp = Class.forName("androidx.core.content.FileProvider");
            Uri u = (Uri) fp.getMethod("getUriForFile", Context.class, String.class, File.class).invoke(null, act, "m.b.fp", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, "*/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivity(Intent.createChooser(i, "Open with"));
        } catch (Exception e) {
            Toast.makeText(act, "Open from One Files: " + f.getName(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onActivityResult(int req, int res, Intent d) {
        if (req == REQ_FILE && fileRes != null && filePrompt != null) {
            GeckoResult<GeckoSession.PromptDelegate.PromptResponse> r = fileRes;
            GeckoSession.PromptDelegate.FilePrompt p = filePrompt;
            fileRes = null;
            filePrompt = null;
            if (res == Activity.RESULT_OK && d != null) {
                ClipData cd = d.getClipData();
                if (cd != null && cd.getItemCount() > 0) {
                    Uri[] uris = new Uri[cd.getItemCount()];
                    for (int i = 0; i < uris.length; i++) uris[i] = cd.getItemAt(i).getUri();
                    r.complete(p.confirm(act, uris));
                    return;
                }
                if (d.getData() != null) {
                    r.complete(p.confirm(act, d.getData()));
                    return;
                }
            }
            r.complete(p.dismiss());
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] g) {
        if (req == REQ_PERM && permCb != null) {
            GeckoSession.PermissionDelegate.Callback cb = permCb;
            permCb = null;
            boolean ok = g != null && g.length > 0;
            if (ok) for (int x : g) if (x != PackageManager.PERMISSION_GRANTED) ok = false;
            if (ok) cb.grant(); else cb.reject();
        } else if (req == REQ_DL_PERM && pendingDl != null) {
            DlTask t = pendingDl;
            pendingDl = null;
            startDownloadService(t);
        }
    }

    private void saveTabs() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tabs.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(tabs.get(i).url);
        }
        sp.edit().putString("tabs", sb.toString()).putInt("cur", cur).apply();
    }

    private void restoreTabs() {
        tabs.clear();
        String raw = sp.getString("tabs", "");
        if (!raw.isEmpty()) {
            for (String u : raw.split("\n", -1)) {
                Tab t = new Tab();
                t.url = u;
                String h = hostOf(u);
                t.title = h.isEmpty() ? "New Tab" : h;
                t.priv = (getFlags(h) == 0);
                t.desktop = isDesktop(h);
                tabs.add(t);
            }
        }
        cur = sp.getInt("cur", 0);
    }

    private void copyText(String txt) {
        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("url", txt));
        Toast.makeText(act, "Copied", Toast.LENGTH_SHORT).show();
    }

    private String guessFilename(String uri, Map<String, String> headers) {
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if ("content-disposition".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                    String v = e.getValue();
                    int idx = v.toLowerCase(Locale.US).indexOf("filename=");
                    if (idx >= 0) {
                        String n = v.substring(idx + 9).trim().replace("\"", "");
                        int sc = n.indexOf(';');
                        if (sc > 0) n = n.substring(0, sc).trim();
                        if (!n.isEmpty()) return n.replace("/", "_");
                    }
                }
            }
        }
        try {
            String seg = Uri.parse(uri).getLastPathSegment();
            if (seg != null && !seg.isEmpty()) return seg.replace("/", "_");
        } catch (Exception ignored) {}
        return "file_" + System.currentTimeMillis();
    }

    private File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 999; i++) {
            File c = new File(dir, base + "_" + i + ext);
            if (!c.exists()) return c;
        }
        return new File(dir, System.currentTimeMillis() + "_" + name);
    }

    private String fmtProg(long done, long total) {
        return total > 0 ? String.format(Locale.US, "%.1f / %.1f MB", done / 1048576.0, total / 1048576.0)
            : String.format(Locale.US, "%.1f MB", done / 1048576.0);
    }

    private String fmtSize(long b) {
        if (b >= 1048576) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        if (b >= 1024) return String.format(Locale.US, "%.0f KB", b / 1024.0);
        return b + " B";
    }

    private long dirSize(File d) {
        if (d == null || !d.exists()) return 0;
        if (d.isFile()) return d.length();
        long s = 0;
        File[] list = d.listFiles();
        if (list != null) for (File f : list) s += dirSize(f);
        return s;
    }

    private void deleteChildren(File d) {
        if (d == null || !d.exists()) return;
        File[] list = d.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) deleteChildren(f);
            f.delete();
        }
    }
}
