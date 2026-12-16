package com.sehome.classic;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * One running emulator: the native process (lib/arm64-v8a or lib/armeabi-v7a/libemu.so, a static
 * ARM executable built from the SDK emulator source in classic/emulator), the screen it shares through a
 * mapped file, and the input commands it reads from its stdin.
 */
final class EmuSession {
    static volatile EmuSession current;

    final Versions.Version version;
    final File log, fbFile;
    final int shellPort;
    private final Process process;
    private final OutputStream input;
    private volatile boolean exited;
    private volatile int exitCode;
    private MappedByteBuffer fb;
    final ShellWatch watch;
    private final AudioOut audio;
    final long started = System.currentTimeMillis();

    private EmuSession(Versions.Version v, Process p, File log, File fb, int port, File sound) {
        version = v; process = p; this.log = log; fbFile = fb; shellPort = port;
        input = p.getOutputStream();
        watch = new ShellWatch(port);
        if (v.phone == Versions.PHONE_NEXUS) watch.homeAfterBoot();
        watch.start();
        audio = new AudioOut(sound);
        audio.start();
        new Thread("emu-wait") {
            @Override public void run() {
                try { exitCode = process.waitFor(); } catch (InterruptedException ignored) {}
                exited = true;
                watch.quit();
                audio.quit();
                synchronized (EmuSession.class) { if (current == EmuSession.this) current = null; }
                if (onExit != null) onExit.run();
            }
        }.start();
    }

    static volatile Runnable onExit;

    static EmuSession start(Context c, Versions.Version v, int sdMb) throws IOException {
        ImageStore.prepare(c, v);
        File img = ImageStore.imagesDir(c, v);
        File sd = ImageStore.sdCard(c, v);
        if (!sd.isFile() && sdMb > 0) SdCard.create(sd, sdMb);

        File run = new File(c.getCacheDir(), "run");
        run.mkdirs();
        File fb = new File(run, "screen.bin");
        fb.delete();
        File log = new File(c.getFilesDir(), "emulator.log");
        // Only one emulator runs at a time, so lock files left by an earlier run that was killed
        // are stale; the emulator could mistake a reused process id for a live owner.
        for (File dir : new File[]{img, ImageStore.dataDir(c, v)}) {
            File[] l = dir.listFiles();
            if (l != null) for (File f : l) if (f.getName().endsWith(".lock")) ImageStore.delete(f);
        }
        int port = 5700 + (int) (Math.random() * 200);

        String exe = c.getApplicationInfo().nativeLibraryDir + "/libemu.so";
        List<String> a = new ArrayList<String>();
        a.add(exe);
        a.add("-sysdir"); a.add(img.getPath());
        File kernel = new File(img, ImageStore.KERNEL);
        if (v.armv7) {
            // The emulator gives an ARMv7 (Cortex-A8) CPU, which Android 4 needs, to a kernel
            // whose file name ends in "-armv7".
            File k7 = new File(img, ImageStore.KERNEL + "-armv7");
            if (k7.length() != kernel.length()) ImageStore.copy(kernel, k7);
            kernel = k7;
        }
        a.add("-kernel"); a.add(kernel.getPath());
        a.add("-ramdisk"); a.add(new File(img, ImageStore.RAMDISK).getPath());
        a.add("-system"); a.add(new File(img, ImageStore.SYSTEM).getPath());
        a.add("-data"); a.add(ImageStore.userData(c, v).getPath());
        a.add("-cache"); a.add(ImageStore.cache(c, v).getPath());
        if (sd.isFile()) { a.add("-sdcard"); a.add(sd.getPath()); }
        a.add("-memory"); a.add(String.valueOf(v.ramMb));
        if (v.lcdW != 320 || v.lcdH != 480) { a.add("-skin"); a.add(v.lcdW + "x" + v.lcdH); }
        a.add("-no-window");
        a.add("-audio"); a.add("wav"); // with EMU_AUDIO: sound goes to a shared ring that AudioOut plays
        a.add("-no-snapshot");
        a.add("-dns-server"); a.add("8.8.8.8,1.1.1.1");
        a.add("-shell-serial"); a.add("tcp:127.0.0.1:" + port + ",server,nowait");
        a.add("-port"); a.add(String.valueOf(5554 + 2 * (int) (Math.random() * 16)));

        ProcessBuilder pb = new ProcessBuilder(a);
        pb.environment().put("HOME", c.getFilesDir().getPath());
        pb.environment().put("ANDROID_SDK_HOME", c.getFilesDir().getPath());
        pb.environment().put("TMPDIR", run.getPath());
        pb.environment().put("ANDROID_TMP", run.getPath()); // the emulator's temp files; /tmp does not exist on Android
        pb.environment().put("EMU_SHM", fb.getPath());
        pb.environment().put("EMU_INPUT", "1");
        File sound = new File(run, "sound.bin");
        sound.delete();
        pb.environment().put("EMU_AUDIO", sound.getPath());
        // The guest keeps UTC; its clock is shifted so it shows the phone's local time.
        pb.environment().put("EMU_TZ_OFFSET",
                String.valueOf(TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000));
        pb.redirectErrorStream(true);
        pb.redirectOutput(log);
        Process p = pb.start();
        EmuSession s = new EmuSession(v, p, log, fb, port, sound);
        current = s;
        return s;
    }

    boolean running() { return !exited; }
    int exitCode() { return exitCode; }

    // ---- input ----

    private synchronized void send(String line) {
        if (exited) return;
        try {
            input.write((line + "\n").getBytes("US-ASCII"));
            input.flush();
        } catch (IOException ignored) {}
    }

    void touch(int x, int y, boolean down) { send("m " + x + " " + y + " " + (down ? 1 : 0)); }
    void key(int linuxCode, boolean down) { send("k " + linuxCode + " " + (down ? 1 : 0)); }
    void trackball(int dx, int dy) { send("t " + dx + " " + dy); }

    void powerOff() {
        send("q");
        new Thread() {
            @Override public void run() {
                try { Thread.sleep(4000); } catch (InterruptedException ignored) {}
                if (!exited) process.destroy();
            }
        }.start();
    }

    // ---- screen ----

    static final class Frame { int width, height, bpp, pitch, counter, backlight; }

    /** Maps the shared screen once the emulator has created it. Returns null until then. */
    synchronized ByteBuffer screen(Frame f) {
        if (fb == null) {
            if (fbFile.length() <= 64) return null;
            try {
                RandomAccessFile r = new RandomAccessFile(fbFile, "r");
                try {
                    fb = r.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, r.length());
                } finally { r.close(); }
                fb.order(ByteOrder.LITTLE_ENDIAN);
            } catch (IOException e) {
                return null;
            }
        }
        if (fb.getInt(0) != 0x46554d45) return null;
        f.width = fb.getInt(4);
        f.height = fb.getInt(8);
        f.bpp = fb.getInt(12);
        f.pitch = fb.getInt(16);
        f.counter = fb.getInt(20);
        f.backlight = fb.getInt(24);
        return fb;
    }

    String logTail(int maxChars) {
        try {
            FileInputStream in = new FileInputStream(log);
            try {
                long len = log.length();
                long skip = Math.max(0, len - maxChars);
                in.skip(skip);
                byte[] b = new byte[(int) (len - skip)];
                int n = 0, r;
                while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
                return new String(b, 0, n, "UTF-8");
            } finally { in.close(); }
        } catch (IOException e) {
            return "";
        }
    }
}
