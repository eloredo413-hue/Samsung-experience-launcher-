package com.sehome.classic;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Where each version's images live, and how they get there: from a Google SDK zip, from another
 * zip that holds them, or from a zip the user picks. Archives are read as a stream, so only the
 * image files are ever written to storage.
 */
final class ImageStore {
    static final String KERNEL = "kernel-qemu", RAMDISK = "ramdisk.img", SYSTEM = "system.img", USERDATA = "userdata.img";
    private static final String[] WANTED = {KERNEL, RAMDISK, SYSTEM, USERDATA};

    interface Progress { void update(String what, long done, long total); boolean cancelled(); }

    static File imagesDir(Context c, Versions.Version v) { return new File(c.getFilesDir(), "images/" + v.id); }
    static File dataDir(Context c, Versions.Version v) { return new File(c.getFilesDir(), "data/" + v.id); }
    static File userData(Context c, Versions.Version v) { return new File(dataDir(c, v), "userdata-qemu.img"); }
    static File cache(Context c, Versions.Version v) { return new File(dataDir(c, v), "cache.img"); }
    static File sdCard(Context c, Versions.Version v) { return new File(dataDir(c, v), "sdcard.img"); }

    static boolean installed(Context c, Versions.Version v) {
        File d = imagesDir(c, v);
        return new File(d, KERNEL).isFile() && new File(d, RAMDISK).isFile() && new File(d, SYSTEM).isFile();
    }

    static long size(File f) {
        if (f.isFile()) return f.length();
        long n = 0;
        File[] l = f.listFiles();
        if (l != null) for (File x : l) n += size(x);
        return n;
    }

    static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) delete(x);
        f.delete();
    }

    /** Wipes apps and settings: the next boot starts from the version's clean userdata. */
    static void factoryReset(Context c, Versions.Version v) {
        userData(c, v).delete();
        cache(c, v).delete();
    }

    /** Creates the writable copies the emulator needs before a boot. */
    static void prepare(Context c, Versions.Version v) throws IOException {
        File d = dataDir(c, v);
        d.mkdirs();
        File ud = userData(c, v);
        if (!ud.isFile()) {
            File init = new File(imagesDir(c, v), USERDATA);
            if (init.isFile()) copy(init, ud);
            else new FileOutputStream(ud).close(); // blank flash: the system formats it on first boot
        }
    }

    static InputStream open(String url, long[] total) throws IOException {
        for (int hop = 0; hop < 8; hop++) {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setInstanceFollowRedirects(false);
            h.setConnectTimeout(20000);
            h.setReadTimeout(60000);
            h.setRequestProperty("User-Agent", "EarlyAndroid/1.0");
            int code;
            try { code = h.getResponseCode(); }
            catch (java.net.UnknownHostException e) { throw new IOException("no internet connection, or " + new URL(url).getHost() + " cannot be reached"); }
            if (code >= 300 && code < 400 && h.getHeaderField("Location") != null) {
                url = new URL(new URL(url), h.getHeaderField("Location")).toString();
                h.disconnect();
                continue;
            }
            if (code != 200) {
                h.disconnect();
                String host = new URL(url).getHost();
                throw new IOException(code == 404 || code == 403 || code == 410
                        ? "this file is no longer on " + host + " (" + code + ")"
                        : host + " answered " + code);
            }
            total[0] = h.getContentLength();
            return h.getInputStream();
        }
        throw new IOException("Too many redirects");
    }

    /**
     * Reads a zip and installs the images found in the folder that best matches {@code dirs}.
     * Returns a short description of what was installed.
     */
    static String installFromZip(Context c, Versions.Version v, InputStream raw, long total,
                                 String[] dirs, Progress p) throws IOException {
        File tmp = new File(c.getCacheDir(), "import");
        delete(tmp);
        tmp.mkdirs();
        // folder in the archive -> (image name -> extracted file)
        Map<String, Map<String, File>> found = new HashMap<String, Map<String, File>>();
        CountingStream in = new CountingStream(raw);
        ZipInputStream z = new ZipInputStream(in);
        try {
            ZipEntry e;
            int n = 0;
            byte[] buf = new byte[1 << 16];
            while ((e = z.getNextEntry()) != null) {
                if (p.cancelled()) throw new IOException("Cancelled");
                String name = e.getName().replace('\\', '/');
                int slash = name.lastIndexOf('/');
                String base = name.substring(slash + 1), dir = slash < 0 ? "" : name.substring(0, slash);
                if (e.isDirectory() || !isWanted(base)) {
                    p.update("Reading the archive", in.count, total);
                    continue;
                }
                Map<String, File> m = found.get(dir);
                if (m == null) { m = new HashMap<String, File>(); found.put(dir, m); }
                File out = new File(tmp, (n++) + "-" + base);
                OutputStream o = new FileOutputStream(out);
                try {
                    int r;
                    while ((r = z.read(buf)) > 0) {
                        o.write(buf, 0, r);
                        p.update("Extracting " + base, in.count, total);
                        if (p.cancelled()) throw new IOException("Cancelled");
                    }
                } finally { o.close(); }
                m.put(base, out);
            }
        } finally {
            try { z.close(); } catch (IOException ignored) {}
        }

        String dir = pick(found, dirs);
        if (dir == null) {
            delete(tmp);
            throw new IOException("No Android system images (system.img and ramdisk.img) were found in this file.");
        }
        Map<String, File> m = found.get(dir);
        File kernel = m.get(KERNEL);
        if (kernel == null) kernel = any(found, KERNEL, dirs);
        if (kernel == null) {
            delete(tmp);
            throw new IOException("The archive has system images but no kernel-qemu.");
        }
        File userdata = m.get(USERDATA);
        if (userdata == null) userdata = any(found, USERDATA, dirs);
        install(c, v, kernel, m.get(RAMDISK), m.get(SYSTEM), userdata);
        String done = dir.isEmpty() ? "(top folder)" : dir;

        // The same archive may hold other versions (the Android Classic package has m3 and 1.1):
        // install those too, so they need no second download.
        for (Versions.Version o : Versions.ALL) {
            if (o == v || installed(c, o)) continue;
            for (Versions.Source src : o.sources) {
                String od = exact(found, src.dirs);
                if (od == null || od.equals(dir)) continue;
                Map<String, File> om = found.get(od);
                File k = om.get(KERNEL);
                if (k == null) break;
                install(c, o, k, om.get(RAMDISK), om.get(SYSTEM), om.get(USERDATA));
                done += "\nAlso installed Android " + o.name + " from " + od;
                break;
            }
        }
        delete(tmp);
        return done;
    }

    private static void install(Context c, Versions.Version v, File kernel, File ramdisk, File system,
                                File userdata) throws IOException {
        File dest = imagesDir(c, v);
        delete(dest);
        dest.mkdirs();
        // A kernel can be shared by two versions' picks, so copy rather than move it.
        copy(kernel, new File(dest, KERNEL));
        move(ramdisk, new File(dest, RAMDISK));
        move(system, new File(dest, SYSTEM));
        if (userdata != null && userdata.isFile()) move(userdata, new File(dest, USERDATA));
        factoryReset(c, v);
    }

    /** The folder that matches one of {@code dirs} and holds a full image set, or null. */
    private static String exact(Map<String, Map<String, File>> found, String[] dirs) {
        if (dirs == null) return null;
        for (String want : dirs)
            for (String d : found.keySet()) {
                Map<String, File> m = found.get(d);
                if (m.containsKey(SYSTEM) && m.containsKey(RAMDISK) && m.containsKey(KERNEL)
                        && (d.endsWith("/" + want) || d.equals(want))) return d;
            }
        return null;
    }

    private static boolean isWanted(String base) {
        for (String w : WANTED) if (w.equals(base)) return true;
        return false;
    }

    private static String pick(Map<String, Map<String, File>> found, String[] dirs) {
        if (dirs != null) {
            for (String want : dirs) {
                for (String d : found.keySet()) {
                    Map<String, File> m = found.get(d);
                    if (m.containsKey(SYSTEM) && m.containsKey(RAMDISK) && (d.endsWith(want) || d.equals(want)))
                        return d;
                }
            }
        }
        String only = null;
        for (String d : found.keySet()) {
            Map<String, File> m = found.get(d);
            if (m.containsKey(SYSTEM) && m.containsKey(RAMDISK)) {
                if (only != null) {
                    // Several image sets and no hint: take the newest-looking folder name.
                    if (d.compareTo(only) > 0) only = d;
                } else only = d;
            }
        }
        return only;
    }

    private static File any(Map<String, Map<String, File>> found, String name, String[] dirs) {
        String best = null;
        for (String d : found.keySet()) {
            if (!found.get(d).containsKey(name)) continue;
            if (best == null || (d.contains("tools") && !best.contains("tools"))) best = d;
        }
        return best == null ? null : found.get(best).get(name);
    }

    static void copy(File from, File to) throws IOException {
        InputStream i = new FileInputStream(from);
        OutputStream o = new FileOutputStream(to);
        try {
            byte[] b = new byte[1 << 16];
            int r;
            while ((r = i.read(b)) > 0) o.write(b, 0, r);
        } finally { i.close(); o.close(); }
    }

    private static void move(File from, File to) throws IOException {
        if (!from.renameTo(to)) { copy(from, to); from.delete(); }
    }

    static final class CountingStream extends java.io.FilterInputStream {
        long count;
        CountingStream(InputStream in) { super(in); }
        @Override public int read() throws IOException { int r = super.read(); if (r >= 0) count++; return r; }
        @Override public int read(byte[] b, int o, int l) throws IOException {
            int r = super.read(b, o, l); if (r > 0) count += r; return r;
        }
        @Override public long skip(long n) throws IOException { long r = super.skip(n); count += r; return r; }
    }

    private ImageStore() {}
}
