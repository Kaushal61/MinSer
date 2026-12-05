package m.b;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class B extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        P w = L.load(c, false);
        if (w != null) try { w.onReceive(c, i); } catch (Throwable ignored) {}
    }
}
