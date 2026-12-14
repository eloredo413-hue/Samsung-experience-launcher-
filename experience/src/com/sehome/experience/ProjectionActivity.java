package com.sehome.experience;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/** Asks for screen capture, for the app pictures in Recents ({@link Thumbs}). */
public class ProjectionActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(m.createScreenCaptureIntent(), 1);
        } catch (Exception e) {
            finish();
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        if (code == RESULT_OK && data != null) {
            ExperienceService.prefs(this).edit().putBoolean(ExperienceService.KEY_THUMBS, true).apply();
            Thumbs.granted(code, data);
        }
        finish();
    }
}
