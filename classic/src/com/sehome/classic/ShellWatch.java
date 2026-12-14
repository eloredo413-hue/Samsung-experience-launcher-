package com.sehome.classic;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Follows the emulated phone's camera service through its root shell (the emulator's
 * -shell-serial port), so the app knows when the old Camera app shows its preview and when it
 * takes a picture. Every early version logs these from CameraService:
 * "startPreview()" (1.5: "startCameraMode"), "takePicture", "stopPreview()" and "disconnect".
 *
 * The shell port takes one connection at a time, so the Terminal pauses this while it is open.
 */
final class ShellWatch extends Thread {
    interface Listener {
        void onPreview(boolean on);
        void onShutter();
    }

    static volatile Listener listener;

    private final int port;
    private volatile boolean stop, paused;
    private volatile Socket socket;
    private volatile boolean previewOn;

    ShellWatch(int port) { super("shell-watch"); this.port = port; setDaemon(true); }

    /** Press Home once Android has started (4.0 can stay on its boot screen until then). */
    private volatile boolean homeAfterBoot;
    void homeAfterBoot() { homeAfterBoot = true; }

    boolean previewOn() { return previewOn; }

    void quit() { stop = true; drop(); interrupt(); }

    /** Lets the Terminal have the shell; {@link #resumeWatch()} takes it back. */
    void pause() { paused = true; drop(); }
    void resumeWatch() { paused = false; interrupt(); }

    private void drop() {
        Socket s = socket;
        socket = null;
        if (s == null) return;
        try {
            OutputStream o = s.getOutputStream();
            o.write(new byte[]{3, '\n'}); // stop logcat so its output does not reach the next user
            o.flush();
            Thread.sleep(150);
        } catch (Exception ignored) {}
        try { s.close(); } catch (Exception ignored) {}
    }

    @Override public void run() {
        while (!stop) {
            if (paused) { nap(1000); continue; }
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", port), 2000);
                s.setSoTimeout(4000);
                socket = s;
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                if (!waitPrompt(in, out)) { s.close(); socket = null; nap(4000); continue; }
                s.setSoTimeout(0);
                // First the log so far, to learn whether the camera is open now (old shutter
                // events are ignored), then only new lines.
                replaying = true;
                if (homeAfterBoot) {
                    homeAfterBoot = false;
                    out.write(("while [ \"$(getprop sys.boot_completed)\" != 1 ]; do sleep 3; done; sleep 4; "
                            + "input keyevent 3\n").getBytes("US-ASCII"));
                }
                out.write(("logcat -d -v brief CameraService:D *:S; echo HIST_\"\"DONE; "
                        + "logcat -c; logcat -v brief CameraService:D *:S\n").getBytes("US-ASCII"));
                out.flush();
                StringBuilder line = new StringBuilder();
                byte[] buf = new byte[2048];
                int n;
                while (!stop && !paused && (n = in.read(buf)) > 0) {
                    for (int i = 0; i < n; i++) {
                        char c = (char) (buf[i] & 0xFF);
                        if (c == '\n' || c == '\r') { handle(line.toString()); line.setLength(0); }
                        else if (line.length() < 400) line.append(c);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                try { s.close(); } catch (Exception ignored) {}
                if (socket == s) socket = null;
            }
            if (previewOn) { previewOn = false; fire(false); }
            nap(3000);
        }
    }

    /** True once the guest shell answers; it only exists after Android's init has run. */
    private boolean waitPrompt(InputStream in, OutputStream out) throws Exception {
        // The echoed command reads READY_""OK; only the shell's answer reads READY_OK.
        out.write("\necho READY_\"\"OK\n".getBytes("US-ASCII"));
        out.flush();
        StringBuilder got = new StringBuilder();
        byte[] buf = new byte[512];
        long end = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < end) {
            int n;
            try { n = in.read(buf); } catch (java.net.SocketTimeoutException e) { return false; }
            if (n <= 0) return false;
            got.append(new String(buf, 0, n, "ISO-8859-1"));
            if (got.indexOf("READY_OK") >= 0) return true;
        }
        return false;
    }

    private boolean replaying;

    private void handle(String l) {
        if (l.contains("HIST_DONE")) {
            replaying = false;
            fire(previewOn);
            return;
        }
        if (!l.contains("CameraService")) return;
        // 1.0 and 1.1 log "startPreview()"; 1.5 logs only "startCameraMode(0)" (1 for video)
        if (l.contains("startPreview") || l.contains("startCameraMode")) {
            previewOn = true;   // also after a picture: the preview is live again
            if (!replaying) fire(true);
        } else if (l.contains("takePicture")) {
            if (replaying) return;
            Listener li = listener;
            if (li != null) li.onShutter();
        } else if (l.contains("stopPreview") || l.contains("disconnect")) {
            boolean was = previewOn;
            previewOn = false;
            if (was && !replaying) fire(false);
        }
    }

    private void fire(boolean on) {
        Listener li = listener;
        if (li != null) li.onPreview(on);
    }

    private void nap(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
