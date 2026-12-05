package m.b;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class A extends Activity {
    public static final int REQ_PATCH = 9901;
    private static boolean hooked;
    private P w;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!hooked) {
            hooked = true;
            final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
            final Context app = getApplicationContext();
            Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
                if (L.isBooting(app)) L.fail(app, "Crash: " + e);
                if (prev != null) prev.uncaughtException(t, e);
            });
        }
        w = L.load(this, true);
        if (w != null) {
            try {
                w.onCreate(this, b);
                new Handler(Looper.getMainLooper()).postDelayed(() -> L.markStable(getApplicationContext()), 4000);
            } catch (Throwable t) {
                handleCrash(t);
            }
        } else {
            showUi();
        }
    }

    public void pickPatch() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_PATCH);
    }

    public void showUi() {
        int dp = (int) (16 * getResources().getDisplayMetrics().density);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFFFFFFFF);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp, dp, dp, dp);

        TextView title = new TextView(this);
        title.setText("m.b Base Shell");
        title.setTextSize(18);
        title.setTextColor(0xFF000000);
        box.addView(title);

        String err = L.getError(this);
        TextView info = new TextView(this);
        info.setText(err.isEmpty() ? "No patch.dex loaded." : err);
        info.setTextSize(13);
        info.setTextColor(err.isEmpty() ? 0xFF444444 : 0xFFB00020);
        info.setPadding(0, dp / 2, 0, dp);
        box.addView(info);

        Button load = new Button(this);
        load.setText("Load patch.dex");
        load.setOnClickListener(v -> pickPatch());
        box.addView(load);

        if (!err.isEmpty() || L.getFile(this) != null) {
            Button reset = new Button(this);
            reset.setText("Reset Patch");
            reset.setOnClickListener(v -> {
                L.clear(this);
                showUi();
            });
            box.addView(reset);
        }

        sv.addView(box);
        setContentView(sv);
    }

    private void safe(Runnable r) {
        if (w == null) return;
        try {
            r.run();
        } catch (Throwable t) {
            handleCrash(t);
        }
    }

    private void handleCrash(Throwable t) {
        L.fail(this, t.toString());
        w = null;
        showUi();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent d) {
        if (req == REQ_PATCH) {
            if (res == RESULT_OK && d != null && d.getData() != null) {
                String err = L.install(this, d.getData());
                if (err != null) {
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                } else if (w == null) {
                    recreate();
                } else {
                    Toast.makeText(this, "Patch saved. Reopen app.", Toast.LENGTH_LONG).show();
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        finish();
                        System.exit(0);
                    }, 1000);
                }
            }
            return;
        }
        safe(() -> w.onActivityResult(req, res, d));
    }

    @Override protected void onStart() { super.onStart(); safe(() -> w.onStart()); }
    @Override protected void onResume() { super.onResume(); safe(() -> w.onResume()); }
    @Override protected void onPause() { L.markStable(this); safe(() -> w.onPause()); super.onPause(); }
    @Override protected void onStop() { safe(() -> w.onStop()); super.onStop(); }
    @Override protected void onRestart() { super.onRestart(); safe(() -> w.onRestart()); }
    @Override protected void onDestroy() { safe(() -> w.onDestroy()); super.onDestroy(); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); safe(() -> w.onNewIntent(i)); }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); safe(() -> w.onSaveInstanceState(b)); }
    @Override public void onRequestPermissionsResult(int req, String[] p, int[] g) { safe(() -> w.onRequestPermissionsResult(req, p, g)); }
    @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); safe(() -> w.onConfigurationChanged(c)); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); safe(() -> w.onWindowFocusChanged(f)); }
    @Override public void onTrimMemory(int l) { super.onTrimMemory(l); safe(() -> w.onTrimMemory(l)); }
    @Override public void onLowMemory() { super.onLowMemory(); safe(() -> w.onLowMemory()); }
    @Override public void onPictureInPictureModeChanged(boolean pip, Configuration c) { super.onPictureInPictureModeChanged(pip, c); safe(() -> w.onPipChanged(pip, c)); }
    @Override protected void onUserLeaveHint() { super.onUserLeaveHint(); safe(() -> w.onUserLeaveHint()); }

    @Override
    public void onBackPressed() {
        if (w != null) {
            try {
                if (w.onBackPressed()) return;
            } catch (Throwable t) {
                handleCrash(t);
                return;
            }
        }
        super.onBackPressed();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (w != null) {
            try {
                if (w.dispatchKeyEvent(e)) return true;
            } catch (Throwable t) {
                handleCrash(t);
            }
        }
        return super.dispatchKeyEvent(e);
    }
}
