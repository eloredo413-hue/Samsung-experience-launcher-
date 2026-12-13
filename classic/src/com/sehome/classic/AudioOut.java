package com.sehome.classic;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Plays the emulated phone's sound. The emulator (started with "-audio wav" and EMU_AUDIO) writes
 * its mixed output into a ring buffer in a shared file: a 64-byte header (magic 'EAUD', rate,
 * channels, bits, ring size, bytes written so far) and then the ring.
 */
final class AudioOut extends Thread {
    private static final int MAGIC = 0x44554145;
    private final File file;
    private volatile boolean stop;

    AudioOut(File f) { super("emu-audio"); file = f; setDaemon(true); }

    void quit() { stop = true; interrupt(); }

    @Override public void run() {
        MappedByteBuffer m = null;
        AudioTrack t = null;
        try {
            // The emulator creates the file when the guest first opens its sound device.
            while (!stop) {
                if (file.length() > 64) {
                    RandomAccessFile r = new RandomAccessFile(file, "r");
                    try { m = r.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, r.length()); } finally { r.close(); }
                    m.order(ByteOrder.LITTLE_ENDIAN);
                    if (m.getInt(0) == MAGIC) break;
                    m = null;
                }
                Thread.sleep(500);
            }
            if (stop || m == null) return;
            int rate = m.getInt(4), ch = m.getInt(8), bits = m.getInt(12), size = m.getInt(16);
            int frame = ch * bits / 8;
            int min = AudioTrack.getMinBufferSize(rate,
                    ch == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO,
                    bits == 16 ? AudioFormat.ENCODING_PCM_16BIT : AudioFormat.ENCODING_PCM_8BIT);
            t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setChannelMask(ch == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(bits == 16 ? AudioFormat.ENCODING_PCM_16BIT : AudioFormat.ENCODING_PCM_8BIT).build())
                    .setBufferSizeInBytes(Math.max(min * 2, rate * frame / 5))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            t.play();
            byte[] buf = new byte[16384];
            long pos = m.getInt(20) & 0xFFFFFFFFL;
            int maxLag = rate * frame / 3; // never play more than ~0.33 s behind
            while (!stop) {
                long w = m.getInt(20) & 0xFFFFFFFFL;
                long avail = (w - pos) & 0xFFFFFFFFL;
                if (avail == 0) { Thread.sleep(10); continue; }
                if (avail > maxLag) {          // fell behind (or the app was paused): skip ahead
                    pos = (w - (maxLag / 2) / frame * frame) & 0xFFFFFFFFL;
                    avail = (w - pos) & 0xFFFFFFFFL;
                }
                while (avail > 0 && !stop) {
                    int off = (int) (pos % size);
                    int n = (int) Math.min(Math.min(avail, buf.length), size - off);
                    n -= n % frame;
                    if (n <= 0) break;
                    java.nio.ByteBuffer d = m.duplicate();
                    d.position(64 + off);
                    d.get(buf, 0, n);
                    t.write(buf, 0, n);
                    pos = (pos + n) & 0xFFFFFFFFL;
                    avail -= n;
                }
            }
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            android.util.Log.w("EarlyAndroid", "sound stopped", e);
        } finally {
            if (t != null) { try { t.stop(); } catch (Exception ignored) {} t.release(); }
        }
    }
}
