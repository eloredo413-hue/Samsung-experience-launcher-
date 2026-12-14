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

    /**
     * Whether the installed system image has a music player (Music.apk; m3 and the other 2007-08
     * prereleases before 0.9 have none). Scans system.img once and remembers the answer.
     */
    static boolean hasMusicApp(Context c, Versions.Version v) {
        File sys = new File(imagesDir(c, v), SYSTEM), note = new File(imagesDir(c, v), "music-app.txt");
        String key = sys.length() + ":" + sys.lastModified();
        try {
            if (note.isFile()) {
                String[] t = readAll(new java.io.FileInputStream(note), 200).trim().split(" ");
                if (t.length == 2 && t[0].equals(key)) return t[1].equals("yes");
            }
        } catch (IOException ignored) {}
        boolean yes = contains(sys, "Music.apk".getBytes());
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(note)) {
            o.write((key + " " + (yes ? "yes" : "no")).getBytes());
        } catch (IOException ignored) {}
        return yes;
    }

    private static boolean contains(File f, byte[] want) {
        try (InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(f), 1 << 16)) {
            byte[] buf = new byte[1 << 20];
            int keep = 0, n;
            while ((n = in.read(buf, keep, buf.length - keep)) > 0) {
                int end = keep + n;
                outer:
                for (int i = 0; i + want.length <= end; i++) {
                    for (int j = 0; j < want.length; j++) if (buf[i + j] != want[j]) continue outer;
                    return true;
                }
                keep = Math.min(want.length - 1, end);
                System.arraycopy(buf, end - keep, buf, 0, keep);
            }
        } catch (IOException ignored) {}
        return false;
    }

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
        for (int hop = 0; hop < 20; hop++) {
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

    /** Where Google's early SDKs were served from; the Internet Archive files captures by address. */
    private static final String[] GOOGLE_HOSTS = {
        "dl.google.com/android/", "dl-ssl.google.com/android/", "code.google.com/android/",
        "dl.google.com/android/archives/",
    };

    /**
     * Finds a saved copy of one of Google's SDK files in the Internet Archive. It asks the
     * archive's capture index (CDX) which complete copies exist and returns the raw-file address of
     * the largest one, or explains that there is none.
     */
    static String wayback(String file) throws IOException {
        String best = null;
        long bestLen = 0;
        int seen = 0;
        for (String host : GOOGLE_HOSTS) {
            String q = "https://web.archive.org/cdx/search/cdx?output=json&fl=timestamp,original,length,statuscode"
                    + "&filter=statuscode:200&url=" + java.net.URLEncoder.encode(host + file, "UTF-8");
            String json;
            try {
                long[] t = {-1};
                InputStream in = open(q, t);
                try { json = readAll(in, 1 << 20); } finally { in.close(); }
            } catch (IOException e) {
                continue;
            }
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\\[\"(\\d{14})\",\"([^\"]+)\",\"(\\d+|-)\",\"200\"\\]").matcher(json);
            while (m.find()) {
                seen++;
                long len = m.group(3).equals("-") ? 0 : Long.parseLong(m.group(3));
                if (best == null || len > bestLen) {
                    bestLen = len;
                    best = "https://web.archive.org/web/" + m.group(1) + "id_/" + m.group(2);
                }
            }
        }
        if (best == null) throw new IOException("the Internet Archive has no saved copy of " + file);
        // The index stores compressed sizes; a full SDK zip is tens of MB, so tiny captures are
        // error pages that were saved with status 200.
        if (bestLen > 0 && bestLen < 2000000)
            throw new IOException("the Internet Archive only has " + seen + " small capture(s) of " + file
                    + ", not the SDK itself");
        return best;
    }

    /**
     * Searches the Internet Archive's uploaded items (not its web captures) for files someone
     * kept: {@code spec} is "search query|file-name pattern". Returns download addresses of the
     * matching zips, largest first, or explains that there are none.
     */
    static java.util.List<String> archiveItems(String spec) throws IOException {
        int bar = spec.lastIndexOf('|');
        String query = spec.substring(0, bar);
        java.util.regex.Pattern want = java.util.regex.Pattern.compile(spec.substring(bar + 1), java.util.regex.Pattern.CASE_INSENSITIVE);
        String q = "https://archive.org/advancedsearch.php?fl%5B%5D=identifier&rows=40&output=json&q="
                + java.net.URLEncoder.encode(query, "UTF-8");
        String json = fetchText(q);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"identifier\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        while (m.find() && ids.size() < 40) ids.add(m.group(1));
        if (ids.isEmpty()) throw new IOException("the Internet Archive has no uploaded item that matches");
        final java.util.Map<String, Long> found = new java.util.HashMap<>();
        java.util.regex.Pattern obj = java.util.regex.Pattern.compile("\\{[^{}]*\\}");
        java.util.regex.Pattern nameP = java.util.regex.Pattern.compile("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        java.util.regex.Pattern sizeP = java.util.regex.Pattern.compile("\"size\"\\s*:\\s*\"?(\\d+)");
        for (String id : ids) {
            String files;
            try { files = fetchText("https://archive.org/metadata/" + java.net.URLEncoder.encode(id, "UTF-8") + "/files"); }
            catch (IOException e) { continue; }
            java.util.regex.Matcher o = obj.matcher(files);
            while (o.find()) {
                String f = o.group();
                java.util.regex.Matcher n = nameP.matcher(f), z = sizeP.matcher(f);
                if (!n.find()) continue;
                String name = n.group(1).replace("\\/", "/");
                long size = z.find() ? Long.parseLong(z.group(1)) : 0;
                if (!want.matcher(name).find() || !name.toLowerCase(java.util.Locale.US).endsWith(".zip")) continue;
                if (size > 0 && size < 2000000) continue;
                StringBuilder url = new StringBuilder("https://archive.org/download/").append(enc(id));
                for (String part : name.split("/")) url.append('/').append(enc(part));
                found.put(url.toString(), size);
            }
        }
        if (found.isEmpty())
            throw new IOException("none of the " + ids.size() + " matching Internet Archive item(s) holds the SDK zip");
        java.util.List<String> urls = new java.util.ArrayList<>(found.keySet());
        java.util.Collections.sort(urls, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) { return Long.compare(found.get(b), found.get(a)); }
        });
        return urls;
    }

    private static String enc(String s) throws IOException {
        return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    private static String fetchText(String url) throws IOException {
        long[] t = {-1};
        InputStream in = open(url, t);
        try { return readAll(in, 4 << 20); } finally { in.close(); }
    }

    static String readAll(InputStream in, int max) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0 && b.size() < max) b.write(buf, 0, n);
        return b.toString("UTF-8");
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
        java.io.PushbackInputStream head = new java.io.PushbackInputStream(raw, 64);
        byte[] magic = new byte[64];
        int got = 0, r0;
        while (got < magic.length && (r0 = head.read(magic, got, magic.length - got)) > 0) got += r0;
        if (got > 0) head.unread(magic, 0, got);
        if (got < 4 || magic[0] != 'P' || magic[1] != 'K') {
            String start = new String(magic, 0, Math.max(0, got), "ISO-8859-1").trim().toLowerCase(java.util.Locale.US);
            throw new IOException(start.startsWith("<") || start.contains("html")
                    ? "the server sent a web page, not the zip file"
                    : "this is not a zip file");
        }
        CountingStream in = new CountingStream(head);
        ZipInputStream z = new ZipInputStream(in);
        java.util.List<String> names = new java.util.ArrayList<String>();
        try {
            ZipEntry e;
            int n = 0;
            byte[] buf = new byte[1 << 16];
            while ((e = z.getNextEntry()) != null) {
                if (p.cancelled()) throw new IOException("Cancelled");
                String name = e.getName().replace('\\', '/');
                if (names.size() < 400) names.add(name);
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
            StringBuilder sample = new StringBuilder();
            for (String n : names) {
                if (!n.endsWith("/") && (n.endsWith(".img") || n.contains("kernel") || n.contains("images/"))) {
                    if (sample.length() > 0) sample.append(", ");
                    sample.append(n);
                    if (sample.length() > 300) break;
                }
            }
            throw new IOException("No Android system images (system.img and ramdisk.img) were found in this file"
                    + (names.isEmpty() ? " (it was empty)." : sample.length() > 0 ? ". Image-like files in it: " + sample
                    : ". It holds " + names.size() + (names.size() >= 400 ? "+" : "") + " files, the first being " + names.get(0) + "."));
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
