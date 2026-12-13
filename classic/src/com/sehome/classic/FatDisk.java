package com.sehome.classic;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Adds, lists and removes files in a FAT32 SD card image while the emulator is off, so music can be
 * put on the card the old Android versions scan at boot. It reads the card's own layout, so it
 * works on cards the guest has written to.
 */
final class FatDisk implements java.io.Closeable {
    static final class Entry {
        final String name; final long size; final int cluster; final boolean dir;
        final long offset; final int slots; // where the entry (and its long-name slots) sits
        Entry(String n, long s, int c, boolean d, long o, int sl) { name = n; size = s; cluster = c; dir = d; offset = o; slots = sl; }
    }

    private final RandomAccessFile r;
    private final int bps, spc, reserved, fats, rootCluster;
    private final long fatSz, dataStart, clusterCount;
    private final int clusterBytes;
    private final int[] fat;
    private boolean fatDirty;
    private int nextFree = 2;

    FatDisk(File f) throws IOException {
        r = new RandomAccessFile(f, "rw");
        byte[] bs = new byte[512];
        r.seek(0);
        r.readFully(bs);
        bps = u16(bs, 11);
        spc = bs[13] & 0xFF;
        reserved = u16(bs, 14);
        fats = bs[16] & 0xFF;
        fatSz = u32(bs, 36);
        rootCluster = (int) u32(bs, 44);
        long totalSec = u16(bs, 19) != 0 ? u16(bs, 19) : u32(bs, 32);
        if (bps != 512 || spc == 0 || fats == 0 || fatSz == 0 || u16(bs, 22) != 0 || (bs[510] & 0xFF) != 0x55)
            throw new IOException("The SD card is not a FAT32 image.");
        dataStart = reserved + fats * fatSz;
        clusterCount = Math.min((totalSec - dataStart) / spc, fatSz * bps / 4 - 2);
        clusterBytes = bps * spc;
        fat = new int[(int) (clusterCount + 2)];
        byte[] raw = new byte[fat.length * 4];
        r.seek((long) reserved * bps);
        r.readFully(raw);
        for (int i = 0; i < fat.length; i++) fat[i] = (int) (u32(raw, i * 4) & 0x0FFFFFFF);
    }

    long freeBytes() {
        long n = 0;
        for (int i = 2; i < fat.length; i++) if (fat[i] == 0) n++;
        return n * clusterBytes;
    }

    /** The folder with this name in the top folder, made if it is missing. Returns its first cluster. */
    int folder(String name) throws IOException {
        for (Entry e : list(rootCluster)) if (e.dir && e.name.equalsIgnoreCase(name)) return e.cluster;
        int c = alloc(1, 0);
        zero(c);
        long now = System.currentTimeMillis();
        // "." and ".."
        byte[] dots = new byte[64];
        shortEntry(dots, 0, ".          ", 0x10, c, 0, now);
        shortEntry(dots, 32, "..         ", 0x10, 0, 0, now);
        r.seek(clusterOffset(c));
        r.write(dots);
        addEntry(rootCluster, name, 0x10, c, 0, now);
        return c;
    }

    List<Entry> list(int dirCluster) throws IOException {
        List<Entry> out = new ArrayList<Entry>();
        StringBuilder lfn = new StringBuilder();
        int lfnSlots = 0;
        byte[] e = new byte[32];
        for (int c = dirCluster; c >= 2 && c < 0x0FFFFFF8; c = fat[c]) {
            long base = clusterOffset(c);
            for (int i = 0; i < clusterBytes; i += 32) {
                r.seek(base + i);
                r.readFully(e);
                int first = e[0] & 0xFF;
                if (first == 0) return out;
                if (first == 0xE5) { lfn.setLength(0); lfnSlots = 0; continue; }
                int attr = e[11] & 0xFF;
                if (attr == 0x0F) {
                    if ((first & 0x40) != 0) { lfn.setLength(0); lfnSlots = 0; }
                    lfn.insert(0, lfnPart(e));
                    lfnSlots++;
                    continue;
                }
                if ((attr & 0x08) != 0 || first == '.') { lfn.setLength(0); lfnSlots = 0; continue; }
                String name = lfnSlots > 0 ? lfn.toString() : shortName(e);
                int cl = (u16(e, 20) << 16) | u16(e, 26);
                out.add(new Entry(name, u32(e, 28), cl, (attr & 0x10) != 0, base + i - 32L * lfnSlots, lfnSlots + 1));
                lfn.setLength(0);
                lfnSlots = 0;
            }
        }
        return out;
    }

    /** Copies a file into the folder. The name is kept as a long file name. */
    void add(int dirCluster, String name, InputStream in, long length) throws IOException {
        name = cleanName(name);
        for (Entry e : list(dirCluster)) if (e.name.equalsIgnoreCase(name)) remove(e);
        int n = (int) Math.max(1, (length + clusterBytes - 1) / clusterBytes);
        if (n > countFree()) throw new IOException("The SD card is full. Erase it or pick a bigger size, then start the version once.");
        int first = alloc(n, 0);
        byte[] buf = new byte[clusterBytes];
        long left = length;
        for (int c = first; left > 0; c = fat[c]) {
            int want = (int) Math.min(clusterBytes, left), got = 0;
            while (got < want) {
                int k = in.read(buf, got, want - got);
                if (k < 0) throw new IOException("The file ended early.");
                got += k;
            }
            r.seek(clusterOffset(c));
            r.write(buf, 0, want);
            left -= want;
        }
        addEntry(dirCluster, name, 0x20, length == 0 ? 0 : first, length, System.currentTimeMillis());
        if (length == 0) free(first);
    }

    void remove(Entry e) throws IOException {
        for (int i = 0; i < e.slots; i++) {
            r.seek(e.offset + 32L * i);
            r.write(0xE5);
        }
        if (e.cluster >= 2) free(e.cluster);
    }

    @Override public void close() throws IOException {
        try { flush(); } finally { r.close(); }
    }

    // ---------------------------------------------------------------- internals

    private void flush() throws IOException {
        if (!fatDirty) return;
        byte[] raw = new byte[fat.length * 4];
        for (int i = 0; i < fat.length; i++) le32(raw, i * 4, fat[i]);
        byte[] keep = new byte[8]; // entries 0 and 1 (media and end marks) stay as they were
        r.seek((long) reserved * bps);
        r.readFully(keep);
        System.arraycopy(keep, 0, raw, 0, 8);
        for (int f = 0; f < fats; f++) {
            r.seek((reserved + f * fatSz) * bps);
            r.write(raw);
        }
        // FSInfo: free count and hint unknown, so the guest recounts.
        byte[] fsi = new byte[8];
        le32(fsi, 0, 0xFFFFFFFF);
        le32(fsi, 4, 0xFFFFFFFF);
        r.seek(bps + 488);
        r.write(fsi);
        fatDirty = false;
    }

    private int countFree() {
        int n = 0;
        for (int i = 2; i < fat.length; i++) if (fat[i] == 0) n++;
        return n;
    }

    /** Allocates a chain of n clusters, linked after {@code after} if that is not 0. */
    private int alloc(int n, int after) throws IOException {
        int first = 0, prev = after;
        for (int k = 0; k < n; k++) {
            int c = -1;
            for (int i = 0; i < fat.length - 2; i++) {
                int cand = 2 + (nextFree - 2 + i) % (fat.length - 2);
                if (fat[cand] == 0) { c = cand; break; }
            }
            if (c < 0) throw new IOException("The SD card is full.");
            fat[c] = 0x0FFFFFFF;
            if (prev != 0) fat[prev] = c;
            if (first == 0) first = c;
            prev = c;
            nextFree = c + 1 < fat.length ? c + 1 : 2;
        }
        fatDirty = true;
        return first;
    }

    private void free(int c) {
        while (c >= 2 && c < fat.length) {
            int next = fat[c];
            fat[c] = 0;
            c = next;
        }
        fatDirty = true;
    }

    private void zero(int c) throws IOException {
        r.seek(clusterOffset(c));
        r.write(new byte[clusterBytes]);
    }

    private long clusterOffset(int c) { return (dataStart + (long) (c - 2) * spc) * bps; }

    private void addEntry(int dir, String longName, int attr, int cluster, long size, long time) throws IOException {
        Set<String> used = new HashSet<String>();
        byte[] e = new byte[32];
        for (int c = dir; c >= 2 && c < 0x0FFFFFF8; c = fat[c]) {
            long base = clusterOffset(c);
            for (int i = 0; i < clusterBytes; i += 32) {
                r.seek(base + i);
                r.readFully(e);
                if (e[0] == 0) break;
                if ((e[0] & 0xFF) != 0xE5 && e[11] != 0x0F) used.add(new String(e, 0, 11, "ISO-8859-1"));
            }
        }
        String sn = makeShort(longName, used);
        int slots = (longName.length() + 12) / 13;
        byte[] run = new byte[32 * (slots + 1)];
        int sum = checksum(sn);
        for (int s = 0; s < slots; s++) {
            int seq = slots - s;           // stored last part first
            int o = 32 * s;
            run[o] = (byte) (seq | (s == 0 ? 0x40 : 0));
            run[o + 11] = 0x0F;
            run[o + 13] = (byte) sum;
            int[] pos = {1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30};
            for (int k = 0; k < 13; k++) {
                int idx = (seq - 1) * 13 + k;
                int ch = idx < longName.length() ? longName.charAt(idx) : idx == longName.length() ? 0 : 0xFFFF;
                le16(run, o + pos[k], ch);
            }
        }
        shortEntry(run, 32 * slots, sn, attr, cluster, size, time);
        long at = findSlots(dir, slots + 1);
        r.seek(at);
        r.write(run);
    }

    /** Offset of n consecutive free directory slots, growing the folder if needed. */
    private long findSlots(int dir, int n) throws IOException {
        int run = 0;
        long start = -1;
        int last = dir;
        byte[] e = new byte[32];
        for (int c = dir; c >= 2 && c < 0x0FFFFFF8; c = fat[c]) {
            last = c;
            long base = clusterOffset(c);
            for (int i = 0; i < clusterBytes; i += 32) {
                r.seek(base + i);
                r.readFully(e);
                int f = e[0] & 0xFF;
                if (f == 0) {
                    // Everything from here on is free, but entries must stay in one cluster chain;
                    // runs may cross into a following cluster, which the loop handles.
                    if (run == 0) start = base + i;
                    if (++run == n) return start;
                } else if (f == 0xE5) {
                    if (run == 0) start = base + i;
                    if (++run == n) return start;
                } else run = 0;
                if (run > 0 && i + 32 == clusterBytes) {
                    // a run that continues into the next cluster is only contiguous on disk if
                    // that cluster directly follows; otherwise start over
                    int next = fat[c];
                    if (next != c + 1) { run = 0; }
                }
            }
        }
        int c = alloc(1, last);
        zero(c);
        return clusterOffset(c);
    }

    private static void shortEntry(byte[] b, int o, String sn, int attr, int cluster, long size, long time) {
        for (int i = 0; i < 11; i++) b[o + i] = (byte) sn.charAt(i);
        b[o + 11] = (byte) attr;
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(time);
        int t = (k.get(Calendar.HOUR_OF_DAY) << 11) | (k.get(Calendar.MINUTE) << 5) | (k.get(Calendar.SECOND) / 2);
        int d = ((k.get(Calendar.YEAR) - 1980) << 9) | ((k.get(Calendar.MONTH) + 1) << 5) | k.get(Calendar.DAY_OF_MONTH);
        le16(b, o + 14, t); le16(b, o + 16, d); le16(b, o + 18, d); le16(b, o + 22, t); le16(b, o + 24, d);
        le16(b, o + 20, cluster >>> 16);
        le16(b, o + 26, cluster & 0xFFFF);
        le32(b, o + 28, size);
    }

    private static String makeShort(String name, Set<String> used) {
        String up = name.toUpperCase(Locale.US);
        int dot = up.lastIndexOf('.');
        String base = dot > 0 ? up.substring(0, dot) : up, ext = dot > 0 ? up.substring(dot + 1) : "";
        base = keep(base);
        ext = keep(ext);
        if (base.isEmpty()) base = "FILE";
        if (ext.length() > 3) ext = ext.substring(0, 3);
        for (int n = 1; n < 1000000; n++) {
            String tail = "~" + n;
            String b = base.length() + tail.length() > 8 ? base.substring(0, 8 - tail.length()) : base;
            String sn = pad(b + tail, 8) + pad(ext, 3);
            if (!used.contains(sn)) return sn;
        }
        throw new IllegalStateException("no short name");
    }

    private static String keep(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "!#$%&'()-@^_`{}~".indexOf(c) >= 0) b.append(c);
            else if (c > 127 || c == ' ' || c == '.' || c == '+' || c == ',' || c == ';' || c == '=' || c == '[' || c == ']') b.append(c == ' ' || c == '.' ? "" : "_");
        }
        return b.toString();
    }

    static String cleanName(String name) {
        StringBuilder b = new StringBuilder();
        for (char c : name.toCharArray()) b.append(c < 32 || "\"*/:<>?\\|".indexOf(c) >= 0 ? '_' : c);
        String s = b.toString().trim();
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (s.length() > 200) {
            int dot = s.lastIndexOf('.');
            String ext = dot > 0 && s.length() - dot <= 6 ? s.substring(dot) : "";
            s = s.substring(0, 200 - ext.length()) + ext;
        }
        return s.isEmpty() ? "file" : s;
    }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append(' ');
        return b.toString();
    }

    private static int checksum(String sn) {
        int sum = 0;
        for (int i = 0; i < 11; i++) sum = (((sum & 1) << 7) + (sum >> 1) + sn.charAt(i)) & 0xFF;
        return sum;
    }

    private static String lfnPart(byte[] e) {
        int[] pos = {1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30};
        StringBuilder b = new StringBuilder();
        for (int p : pos) {
            int ch = u16(e, p);
            if (ch == 0 || ch == 0xFFFF) break;
            b.append((char) ch);
        }
        return b.toString();
    }

    private static String shortName(byte[] e) {
        String base = new String(e, 0, 8, java.nio.charset.Charset.forName("ISO-8859-1")).trim();
        String ext = new String(e, 8, 3, java.nio.charset.Charset.forName("ISO-8859-1")).trim();
        return ext.isEmpty() ? base : base + "." + ext;
    }

    private static int u16(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8); }
    private static long u32(byte[] b, int o) { return (u16(b, o) | ((long) u16(b, o + 2) << 16)) & 0xFFFFFFFFL; }
    private static void le16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }
    private static void le32(byte[] b, int o, long v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i)); }
}
