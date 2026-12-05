package m.b;

import android.app.Activity;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.KeyEvent;

public abstract class P {
    public void onCreate(Activity a, Bundle b) {}
    public void onStart() {}
    public void onResume() {}
    public void onPause() {}
    public void onStop() {}
    public void onRestart() {}
    public void onDestroy() {}
    public void onNewIntent(Intent i) {}
    public void onSaveInstanceState(Bundle b) {}
    public void onActivityResult(int req, int res, Intent d) {}
    public void onRequestPermissionsResult(int req, String[] p, int[] g) {}
    public void onConfigurationChanged(Configuration c) {}
    public void onWindowFocusChanged(boolean f) {}
    public void onTrimMemory(int l) {}
    public void onLowMemory() {}
    public boolean onBackPressed() { return false; }
    public boolean dispatchKeyEvent(KeyEvent e) { return false; }
    public void onPipChanged(boolean pip, Configuration c) {}
    public void onUserLeaveHint() {}
    public void onServiceCreate(Service s) {}
    public int onServiceStart(Service s, Intent i, int f, int id) { return Service.START_NOT_STICKY; }
    public void onServiceDestroy(Service s) {}
    public void onServiceTaskRemoved(Service s, Intent i) {}
    public void onReceive(Context c, Intent i) {}
}
