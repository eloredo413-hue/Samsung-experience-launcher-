package com.sehome.panel;

import android.content.Context;
import android.os.Build;
import android.util.Log;

/** Saves the last crash so the setup screen can show and share it. */
final class CrashLog {
    static final String KEY = "last_crash";

    static void install(final Context ctx) {
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (prev instanceof Handler) return;
        Thread.setDefaultUncaughtExceptionHandler(new Handler(app, prev));
    }

    private static final class Handler implements Thread.UncaughtExceptionHandler {
        private final Context app;
        private final Thread.UncaughtExceptionHandler prev;

        Handler(Context app, Thread.UncaughtExceptionHandler prev) {
            this.app = app;
            this.prev = prev;
        }

        @Override
        public void uncaughtException(Thread t, Throwable e) {
            try {
                String report = "Experience Panel crashed\n\nDevice: " + Build.FINGERPRINT
                        + "\nThread: " + t.getName() + "\n\n" + Log.getStackTraceString(e);
                app.getSharedPreferences(PanelService.PREFS, Context.MODE_PRIVATE)
                        .edit().putString(KEY, report).commit();
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(t, e);
        }
    }
}
