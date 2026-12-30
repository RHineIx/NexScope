package dev.rhineix.nexscope;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Talks to the bundled native helper running as root via su. */
public final class Engine {
    public interface Callback { void onResult(List<String> lines, String error); }

    private static Engine instance;
    public static synchronized Engine get(Context ctx) {
        if (instance == null) instance = new Engine(ctx.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Process proc;
    private BufferedReader in;
    private OutputStreamWriter out;

    // Shared session state (main UI + overlay).
    public volatile boolean connected;
    public volatile int pid = -1;
    public volatile String procName = "";
    public volatile String type = "i32";
    public volatile String region = "game";
    public volatile long count = -1;
    public final Set<String> frozen = new HashSet<>();

    private Engine(Context app) { this.app = app; }

    private File extractAsset(String assetName) throws IOException {
        File dst = new File(app.getFilesDir(), assetName);
        try (InputStream is = app.getAssets().open(assetName);
             FileOutputStream fos = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
        }
        try { Os.chmod(dst.getAbsolutePath(), 0755); } catch (Exception ignored) {}
        return dst;
    }

    private synchronized void ensureStarted() throws IOException {
        if (proc != null && connected) return;
        File helper = extractAsset("nexscope-helper");
        File speedLib = extractAsset("libnexscope_speed.so");
        String cmd = "cp '" + helper.getAbsolutePath() + "' /data/local/tmp/nexscope-helper"
                + " && chmod 755 /data/local/tmp/nexscope-helper"
                + " && cp '" + speedLib.getAbsolutePath() + "' /data/local/tmp/libnexscope_speed.so"
                + " && chmod 755 /data/local/tmp/libnexscope_speed.so"
                + " && (chcon u:object_r:apk_data_file:s0 /data/local/tmp/libnexscope_speed.so 2>/dev/null || true)"
                + " && exec /data/local/tmp/nexscope-helper";
        proc = new ProcessBuilder("su", "-c", cmd).start();
        // Drain stderr separately so su/root-manager noise never corrupts the protocol.
        Thread drain = new Thread(() -> {
            try (BufferedReader err = new BufferedReader(
                    new InputStreamReader(proc.getErrorStream()))) {
                while (err.readLine() != null) { /* discard */ }
            } catch (IOException ignored) {}
        });
        drain.setDaemon(true);
        drain.start();
        in = new BufferedReader(new InputStreamReader(proc.getInputStream()));
        out = new OutputStreamWriter(proc.getOutputStream());
        List<String> r = requestLocked("ping");
        if (r.isEmpty() || !r.get(0).startsWith("OK"))
            throw new IOException("helper did not respond: " + r);
        connected = true;
    }

    private final Object writeLock = new Object();

    private List<String> requestLocked(String command) throws IOException {
        synchronized (writeLock) {
            out.write(command); out.write("\n"); out.flush();
        }
        List<String> lines = new ArrayList<>();
        String line;
        while ((line = in.readLine()) != null) {
            if (line.equals("END")) return lines;
            lines.add(line);
        }
        connected = false;
        throw new IOException("helper exited");
    }

    /** Blocking request; call off the main thread. */
    public synchronized List<String> request(String command) throws IOException {
        ensureStarted();
        List<String> r = requestLocked(command);
        if (command.startsWith("scan ") || command.startsWith("aob ")
                || command.startsWith("text ") || command.startsWith("refine ")
                || command.equals("count")) {
            if (!r.isEmpty() && r.get(0).startsWith("OK")) {
                try { count = Long.parseLong(r.get(0).substring(3).trim().split(" ")[0]); }
                catch (Exception ignored) {}
            }
        }
        return r;
    }

    public void async(String command, Callback cb) {
        io.execute(() -> {
            try {
                List<String> r = request(command);
                main.post(() -> cb.onResult(r, null));
            } catch (Exception e) {
                connected = false;
                main.post(() -> cb.onResult(null, String.valueOf(e.getMessage())));
            }
        });
    }

    public void connect(Callback cb) { async("ping", cb); }

    /**
     * Fire-and-forget cancel for a running scan/refine: written directly,
     * bypassing the single-thread request queue (which is blocked waiting
     * for that scan). The helper sends no response to "cancel", so the
     * protocol stays in sync and the scan returns partial results.
     */
    public void cancel() {
        OutputStreamWriter w = out;
        if (w == null) return;
        synchronized (writeLock) {
            try { w.write("cancel\n"); w.flush(); } catch (IOException ignored) {}
        }
    }

    public static boolean isOk(List<String> r) {
        return r != null && !r.isEmpty() && r.get(0).startsWith("OK");
    }
    public static String errOf(List<String> r, String error) {
        if (error != null) return error;
        if (r != null && !r.isEmpty()) return r.get(0);
        return "no response";
    }
}
