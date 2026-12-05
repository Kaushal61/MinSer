package m.b;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import dalvik.system.DexClassLoader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public final class L {
    private static P inst;

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("mb_p", 0);
    }

    public static synchronized P load(Context c, boolean guard) {
        if (inst != null) return inst;
        SharedPreferences p = sp(c);
        String fn = p.getString("f", null);
        if (fn == null) return null;
        if (guard && p.getBoolean("boot", false)) {
            fail(c, "Last patch crashed during startup");
            return null;
        }
        File dir = c.getApplicationContext().getDir("p", 0);
        File f = new File(dir, fn);
        if (!f.exists() || f.length() < 40) return null;
        if (guard) p.edit().putBoolean("boot", true).commit();
        try {
            f.setReadOnly();
            File odex = new File(c.getApplicationContext().getCodeCacheDir(), "o");
            odex.mkdirs();
            DexClassLoader cl = new DexClassLoader(
                f.getAbsolutePath(),
                odex.getAbsolutePath(),
                null,
                L.class.getClassLoader()
            );
            inst = (P) cl.loadClass("m.b.W").getDeclaredConstructor().newInstance();
            return inst;
        } catch (Throwable t) {
            fail(c, "Load failed: " + t);
            return null;
        }
    }

    public static boolean isBooting(Context c) {
        return sp(c).getBoolean("boot", false);
    }

    public static void markStable(Context c) {
        sp(c).edit().putBoolean("boot", false).apply();
    }

    public static synchronized void fail(Context c, String msg) {
        inst = null;
        sp(c).edit().remove("f").putBoolean("boot", false).putString("err", msg).commit();
    }

    public static synchronized void clear(Context c) {
        inst = null;
        sp(c).edit().clear().commit();
        clean(c.getApplicationContext().getDir("p", 0));
        clean(new File(c.getApplicationContext().getCodeCacheDir(), "o"));
    }

    public static synchronized String install(Context c, Uri u) {
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            if (in == null) return "Cannot read file";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 2 * 1024 * 1024) return "File too large (>2 MB)";
                out.write(buf, 0, n);
            }
            byte[] data = out.toByteArray();
            if (data.length < 40 || data[0] != 'd' || data[1] != 'e' || data[2] != 'x' || data[3] != '\n') {
                return "Not a valid .dex file";
            }
            Context app = c.getApplicationContext();
            File dir = app.getDir("p", 0);
            clean(dir);
            clean(new File(app.getCodeCacheDir(), "o"));
            String fn = "p_" + System.currentTimeMillis() + ".dex";
            File dst = new File(dir, fn);
            try (FileOutputStream fos = new FileOutputStream(dst)) {
                fos.write(data);
            }
            inst = null;
            sp(app).edit().putString("f", fn).putBoolean("boot", false).remove("err").commit();
            return null;
        } catch (Throwable t) {
            return "Install error: " + t;
        }
    }

    public static String getError(Context c) {
        return sp(c).getString("err", "");
    }

    public static String getFile(Context c) {
        return sp(c).getString("f", null);
    }

    private static void clean(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) clean(f);
            f.delete();
        }
    }
}
