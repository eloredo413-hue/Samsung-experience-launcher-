package com.sehome.experience;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The apps for the Recents screen, newest last. Android 10 does not give other
 * apps the system's recent tasks, so the list is built from the apps the
 * accessibility service sees coming to the front.
 */
final class RecentApps {
    private static final int MAX = 20;
    private final Context ctx;
    private final SharedPreferences prefs;
    private final List<String> list = new ArrayList<>();
    private String home;

    RecentApps(Context ctx) {
        this.ctx = ctx;
        prefs = ctx.getSharedPreferences("recents", Context.MODE_PRIVATE);
        String s = prefs.getString("apps", "");
        if (!s.isEmpty()) list.addAll(Arrays.asList(s.split(",")));
        home = findHome();
    }

    private String findHome() {
        try {
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null ? ri.activityInfo.packageName : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Called for every app that comes to the front. */
    void opened(String pkg) {
        if (pkg == null || pkg.equals(ctx.getPackageName()) || pkg.equals("com.android.systemui")
                || pkg.equals("android")) {
            return;
        }
        if (home == null) home = findHome();
        if (pkg.equals(home)) return;
        if (ctx.getPackageManager().getLaunchIntentForPackage(pkg) == null) return;
        if (!list.isEmpty() && list.get(list.size() - 1).equals(pkg)) return;
        list.remove(pkg);
        list.add(pkg);
        while (list.size() > MAX) list.remove(0);
        save();
    }

    void remove(String pkg) {
        list.remove(pkg);
        save();
    }

    void clear() {
        list.clear();
        save();
    }

    /** Oldest first, newest last; apps that were uninstalled are dropped. */
    List<String> get() {
        List<String> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        for (String p : list) {
            if (pm.getLaunchIntentForPackage(p) != null) out.add(p);
        }
        return out;
    }

    private void save() {
        prefs.edit().putString("apps", TextUtils.join(",", list)).apply();
    }
}
