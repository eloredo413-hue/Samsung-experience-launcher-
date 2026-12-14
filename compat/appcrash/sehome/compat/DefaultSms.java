package sehome.compat;

import android.content.Intent;
import android.os.Build;

/**
 * Samsung Experience-era apps ask to become the default SMS app with
 * Telephony.ACTION_CHANGE_DEFAULT sent to com.android.settings. On Android 10
 * Settings no longer handles it (the role moved to PermissionController), so the
 * request fails and the app shows "go to Settings > Default apps". This turns the
 * intent into the Android 10 role request, which shows the normal
 * "Set ... as your default SMS app?" prompt.
 */
public final class DefaultSms {
    private DefaultSms() { }

    public static void fix(Intent i) {
        if (i == null) return;
        if (Build.VERSION.SDK_INT >= 29
                && "android.provider.Telephony.ACTION_CHANGE_DEFAULT".equals(i.getAction())) {
            i.setAction("android.app.role.action.REQUEST_ROLE");
            i.setPackage(null);
            i.putExtra("android.app.extra.ROLE_NAME", "android.app.role.SMS");
        } else {
            i.setPackage("com.android.settings");
        }
    }
}
