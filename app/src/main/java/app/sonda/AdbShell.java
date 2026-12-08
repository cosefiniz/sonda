package app.sonda;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.*;

import io.github.muntashirakon.adb.AdbStream;

/**
 * Runs one shell command on the connected phone and returns its full output.
 *
 * libadb-android 3.1.1 has two stream-end bugs we work around here:
 *  1. AdbInputStream.read() returns -1 as soon as the peer closes the stream, dropping data still in
 *     the stream's internal buffer (long outputs such as getprop / dumpsys were cut at 16–48 KB).
 *  2. If the peer closes while packets are still queued, the reader waits forever after draining them
 *     (commands "timed out" even though they had finished).
 * So we read through AdbStream.read() (which serves its buffer first) and end the command with a unique
 * marker: when the marker arrives, every byte before it has arrived too, whatever the close handshake does.
 */
public final class AdbShell {
    private AdbShell() {}

    public static final String TIMEOUT_MARK = "\n[zaman aşımı]";

    public static String run(AdbManager m, String cmd, int timeoutSec, ExecutorService pool) throws Exception {
        String mark = "@@SONDA_EOF_" + UUID.randomUUID().toString().replace("-", "") + "@@";
        AdbStream s = m.openStream("shell:( " + cmd + "\n); printf '\\n%s\\n' " + mark);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] markBytes = mark.getBytes(StandardCharsets.US_ASCII);
        Future<Boolean> f = pool.submit(() -> {
            byte[] buf = new byte[65536];
            try {
                while (true) {
                    int n = s.read(buf, 0, buf.length);
                    if (n < 0) return false;
                    if (n == 0) continue;
                    synchronized (out) {
                        out.write(buf, 0, n);
                        if (endsWithMark(out, markBytes)) return true;
                    }
                }
            } catch (IOException closed) {
                return false;   // stream closed by the peer with nothing left to read
            }
        });
        boolean timedOut = false;
        try { f.get(timeoutSec, TimeUnit.SECONDS); }
        catch (TimeoutException e) { timedOut = true; f.cancel(true); }
        try { s.close(); } catch (Throwable ignored) {}
        String text;
        synchronized (out) { text = new String(out.toByteArray(), StandardCharsets.UTF_8); }
        int at = text.lastIndexOf("\n" + mark);
        if (at >= 0) text = text.substring(0, at);
        text = text.replace("\r\n", "\n");
        return timedOut ? text + TIMEOUT_MARK : text;
    }

    /** True when the marker appears in the last few KB written (it is followed only by a newline). */
    private static boolean endsWithMark(ByteArrayOutputStream out, byte[] mark) {
        byte[] all = out.toByteArray();
        int from = Math.max(0, all.length - mark.length - 4096);
        outer:
        for (int i = all.length - mark.length; i >= from; i--) {
            for (int j = 0; j < mark.length; j++) if (all[i + j] != mark[j]) continue outer;
            return true;
        }
        return false;
    }
}
