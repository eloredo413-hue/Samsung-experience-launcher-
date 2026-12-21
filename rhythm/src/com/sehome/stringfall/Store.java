package com.sehome.stringfall;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.security.MessageDigest;

/** Settings, best scores and the cache of analysed songs. */
public final class Store {
    private Store() {}

    public static final String[] GRADES = {"S", "A", "B", "C", "D"};
    public static final int[] GRADE_COLORS = {0xFFFFC21A, 0xFF3CE07A, 0xFF3A9BFF, 0xFFB060FF, 0xFF9A9AA4};

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("stringfall", Context.MODE_PRIVATE); }

    // Note speed 1..5: how many seconds of the song the highway shows.
    public static int speed(Context c) { return prefs(c).getInt("speed", 3); }
    public static float viewSeconds(int speed) { return new float[]{2.6f, 2.15f, 1.8f, 1.5f, 1.25f}[Math.max(0, Math.min(4, speed - 1))]; }
    /** Milliseconds the sound comes out after the player says it does. */
    public static int delay(Context c) { return prefs(c).getInt("delay", 0); }
    public static int difficulty(Context c) { return prefs(c).getInt("diff", Chart.MEDIUM); }

    public static void set(Context c, String k, int v) { prefs(c).edit().putInt(k, v).commit(); }

    public static String key(String uri, long size) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest((uri + "|" + size).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString((uri + size).hashCode());
        }
    }

    /** {score, grade index} or null. */
    public static int[] best(Context c, String key, int diff) {
        String v = prefs(c).getString("best:" + key + ":" + diff, null);
        if (v == null) return null;
        String[] p = v.split(",");
        try { return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])}; }
        catch (Exception e) { return null; }
    }

    /** Saves the score if it beats the old one; returns true if it did. */
    public static boolean offer(Context c, String key, int diff, int score, int grade) {
        int[] old = best(c, key, diff);
        if (old != null && old[0] >= score) return false;
        prefs(c).edit().putString("best:" + key + ":" + diff, score + "," + grade).commit();
        return true;
    }

    public static File cacheFile(Context c, String key) {
        File d = new File(c.getCacheDir(), "songs");
        d.mkdirs();
        return new File(d, key + ".sff");
    }

    public static void clearCache(Context c) {
        File d = new File(c.getCacheDir(), "songs");
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }

    public static int grade(float acc, int misses) {
        if (acc >= 0.95f && misses == 0) return 0;
        if (acc >= 0.88f) return 1;
        if (acc >= 0.75f) return 2;
        if (acc >= 0.6f) return 3;
        return 4;
    }
}
