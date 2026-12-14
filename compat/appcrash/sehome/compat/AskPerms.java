package sehome.compat;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.Build;
import android.os.Bundle;
import java.util.ArrayList;

/**
 * Built-in Samsung apps get their runtime permissions (storage, contacts, SMS,
 * phone, camera, microphone, location, calendar) granted by the firmware, so
 * they never ask. Installed as a normal app they would run without them: the
 * Gallery shows no photos, Contacts shows no one, and so on. This asks once per
 * launch of the app's process, from the first screen that opens, for every
 * dangerous permission the app declares and doesn't have yet.
 */
public final class AskPerms implements Application.ActivityLifecycleCallbacks {
    private static boolean asked;

    static void install(Context app) {
        if (Build.VERSION.SDK_INT < 23 || !(app instanceof Application)) return;
        ((Application) app).registerActivityLifecycleCallbacks(new AskPerms());
    }

    @Override public void onActivityResumed(Activity a) {
        if (asked) return;
        asked = true;
        try {
            PackageManager pm = a.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(a.getPackageName(), PackageManager.GET_PERMISSIONS);
            if (pi.requestedPermissions == null) return;
            ArrayList<String> missing = new ArrayList<>();
            for (String p : pi.requestedPermissions) {
                if (a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) continue;
                PermissionInfo info;
                try {
                    info = pm.getPermissionInfo(p, 0);
                } catch (PackageManager.NameNotFoundException e) {
                    continue;
                }
                int base = info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
                if (base == PermissionInfo.PROTECTION_DANGEROUS) missing.add(p);
            }
            if (!missing.isEmpty()) a.requestPermissions(missing.toArray(new String[0]), 0x5E5E);
        } catch (Throwable ignored) {
        }
    }

    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
