package com.sehome.stringfall;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.LayerIIIDecoder;
import javazoom.jl.decoder.OutputChannels;

/**
 * What the game knows about a song: for every MP3 granule (576 samples, about 13 ms)
 * the loudness in eight frequency bands, in half-decibel steps. It is read straight
 * from the MP3's own frequency lines, so no audio has to be synthesised.
 *
 * One thread fills it ({@link #analyse}); others read up to {@link #count}.
 */
public final class Features implements LayerIIIDecoder.SpectrumListener {
    public static final int BANDS = 8;
    private static final float[] EDGES = {0, 120, 250, 500, 1000, 2000, 4000, 8000, 30000};
    private static final int MAGIC = 0x53464631; // "SFF1"

    public volatile byte[] q = new byte[BANDS * 8192];
    public volatile int count;
    public volatile boolean done, failed;
    public volatile boolean cancel;
    public float rate = 44100f / 576f; // granules per second
    public String error;
    /** Called on the analysing thread every hundred granules or so. */
    public Runnable onProgress;

    private final int[] bandOf = new int[576];
    private final float[] e = new float[BANDS];

    /** Band loudness in dB (about -100 .. +27). */
    public float db(int g, int b) { return (q[g * BANDS + b] & 0xff) * 0.5f - 100f; }
    public float seconds() { return count / rate; }

    public void analyse(InputStream in) {
        try {
            Bitstream bs = new Bitstream(new BufferedInputStream(in, 65536));
            LayerIIIDecoder dec = null;
            Header h = bs.readFrame();
            while (h != null && !cancel) {
                if (h.layer() == 3) {
                    if (dec == null) {
                        int sr = h.frequency();
                        rate = sr / 576f;
                        for (int i = 0; i < 576; i++) {
                            float f = (i + 0.5f) * sr / 1152f;
                            int b = 0;
                            while (b < BANDS - 1 && f >= EDGES[b + 1]) b++;
                            bandOf[i] = b;
                        }
                        dec = new LayerIIIDecoder(bs, h, null, null, null, OutputChannels.BOTH_CHANNELS);
                        dec.spectrumListener = this;
                    }
                    try { dec.decodeFrame(); }
                    catch (RuntimeException damaged) { /* skip a broken frame */ }
                }
                bs.closeFrame();
                h = bs.readFrame();
            }
            if (dec == null && !cancel) { failed = true; error = "This file has no MP3 audio in it."; }
        } catch (Exception ex) {
            if (count < rate * 5) { failed = true; error = "Could not read this MP3 (" + ex.getClass().getSimpleName() + ")."; }
        } finally {
            try { in.close(); } catch (IOException ignored) {}
            done = true;
        }
    }

    @Override
    public void granule(float[][] left, float[][] right, int blockType) {
        for (int b = 0; b < BANDS; b++) e[b] = 0;
        for (int sb = 0, i = 0; sb < 32; sb++) {
            float[] l = left[sb], r = right != null ? right[sb] : null;
            for (int ss = 0; ss < 18; ss++, i++) {
                float v = l[ss] * l[ss];
                if (r != null) v += r[ss] * r[ss];
                e[bandOf[i]] += v;
            }
        }
        byte[] a = q;
        int n = count;
        if ((n + 1) * BANDS > a.length) {
            byte[] bigger = new byte[a.length * 2];
            System.arraycopy(a, 0, bigger, 0, n * BANDS);
            q = a = bigger;
        }
        for (int b = 0; b < BANDS; b++) {
            double d = 10 * Math.log10(e[b] + 1e-11);
            int v = (int) Math.round((d + 100) * 2);
            a[n * BANDS + b] = (byte) (v < 0 ? 0 : v > 255 ? 255 : v);
        }
        count = n + 1;
        if (onProgress != null && (n & 127) == 127) onProgress.run();
    }

    // ---- cache ------------------------------------------------------------------
    public void save(File f) {
        try {
            DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)));
            o.writeInt(MAGIC); o.writeFloat(rate); o.writeInt(count);
            o.write(q, 0, count * BANDS);
            o.close();
        } catch (IOException ignored) { f.delete(); }
    }

    public static Features load(File f) {
        if (!f.exists()) return null;
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)));
            try {
                if (in.readInt() != MAGIC) return null;
                Features x = new Features();
                x.rate = in.readFloat();
                int n = in.readInt();
                byte[] a = new byte[Math.max(n * BANDS, BANDS)];
                in.readFully(a, 0, n * BANDS);
                x.q = a; x.count = n; x.done = true;
                return x;
            } finally { in.close(); }
        } catch (IOException e) { return null; }
    }
}
