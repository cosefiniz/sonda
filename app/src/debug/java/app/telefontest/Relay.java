package app.telefontest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

import io.github.muntashirakon.adb.AdbStream;

/**
 * Debug relay: lets the PC (over USB adb, which holds android.permission.DUMP) run a shell command on the
 * phone this app is connected to. Output goes to Android/data/app.telefontest/files/relay/<id>.txt.
 *   am broadcast -n app.telefontest/.Relay --es b64 <base64 cmd> --es id x [--es host h --ei port p] [--ei t 60]
 */
public class Relay extends BroadcastReceiver {
    static final ExecutorService EX = Executors.newSingleThreadExecutor();
    static final ExecutorService RD = Executors.newCachedThreadPool();

    @Override public void onReceive(Context ctx, Intent in) {
        Context app = ctx.getApplicationContext();
        String rawId = in.getStringExtra("id");
        String id = rawId == null || !rawId.matches("[A-Za-z0-9_-]{1,40}") ? "out" : rawId;
        String b64 = in.getStringExtra("b64");
        String host = in.getStringExtra("host");
        int port = in.getIntExtra("port", -1), t = in.getIntExtra("t", 60);
        EX.submit(() -> {
            File dir = new File(app.getExternalFilesDir(null), "relay");
            dir.mkdirs();
            File out = new File(dir, id + ".txt"), done = new File(dir, id + ".done");
            out.delete(); done.delete();
            String res;
            try {
                AdbManager m = AdbManager.get(app);
                if (host != null && port > 0) { try { m.disconnect(); } catch (Throwable ignored) {} m.connect(host, port); }
                String cmd = new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
                res = exec(app, cmd, t);
            } catch (Throwable e) {
                StringWriter sw = new StringWriter(); e.printStackTrace(new PrintWriter(sw));
                res = "RELAY_ERROR " + sw;
            }
            try (OutputStream os = new FileOutputStream(out)) { os.write(res.getBytes(StandardCharsets.UTF_8)); } catch (IOException ignored) {}
            try { new FileOutputStream(done).close(); } catch (IOException ignored) {}
        });
    }

    static String exec(Context c, String cmd, int timeoutSec) throws Exception {
        AdbStream s = AdbManager.get(c).openStream("shell:" + cmd);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Future<?> f = RD.submit(() -> {
            try (InputStream in = s.openInputStream()) {
                byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0) synchronized (out) { out.write(buf, 0, n); }
            } catch (Throwable ignored) {}
        });
        try { f.get(timeoutSec, TimeUnit.SECONDS); }
        catch (TimeoutException e) { try { s.close(); } catch (Throwable ignored) {} }
        try { s.close(); } catch (Throwable ignored) {}
        synchronized (out) { return new String(out.toByteArray(), StandardCharsets.UTF_8); }
    }
}
