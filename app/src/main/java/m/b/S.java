package m.b;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

public class S extends Service {
    @Override
    public void onCreate() {
        super.onCreate();
        P w = L.load(this, false);
        if (w != null) try { w.onServiceCreate(this); } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent i, int f, int id) {
        P w = L.load(this, false);
        if (w != null) try { return w.onServiceStart(this, i, f, id); } catch (Throwable ignored) {}
        stopSelf(id);
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent i) {
        P w = L.load(this, false);
        if (w != null) try { w.onServiceTaskRemoved(this, i); } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        P w = L.load(this, false);
        if (w != null) try { w.onServiceDestroy(this); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
