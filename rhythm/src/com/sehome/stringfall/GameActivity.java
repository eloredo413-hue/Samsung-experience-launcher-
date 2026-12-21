package com.sehome.stringfall;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

/** Plays one song. */
public class GameActivity extends Activity {
    private GameView game;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        game = new GameView(this, getIntent().getStringExtra("uri"), getIntent().getStringExtra("title"),
                getIntent().getStringExtra("artist"), getIntent().getStringExtra("key"),
                getIntent().getIntExtra("diff", Chart.MEDIUM));
        game.demo = getIntent().getBooleanExtra("demo", false);
        setContentView(game);
        hideBars();
    }

    private void hideBars() {
        int f = View.SYSTEM_UI_FLAG_LOW_PROFILE;
        if (Build.VERSION.SDK_INT >= 19) f = 0x00001000 /* IMMERSIVE_STICKY */ | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        game.setSystemUiVisibility(f);
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) hideBars();
    }

    @Override
    protected void onPause() {
        super.onPause();
        game.pauseGame();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        game.release();
    }

    @Override
    public void onBackPressed() {
        if (!game.back()) finish();
    }

    // Keyboards: 1-5, or the home row (A S D F G / H J K L ;).
    private static int lane(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_1: case KeyEvent.KEYCODE_A: case KeyEvent.KEYCODE_DPAD_LEFT: return 0;
            case KeyEvent.KEYCODE_2: case KeyEvent.KEYCODE_S: case KeyEvent.KEYCODE_DPAD_UP: return 1;
            case KeyEvent.KEYCODE_3: case KeyEvent.KEYCODE_D: case KeyEvent.KEYCODE_DPAD_CENTER: return 2;
            case KeyEvent.KEYCODE_4: case KeyEvent.KEYCODE_F: case KeyEvent.KEYCODE_DPAD_DOWN: return 3;
            case KeyEvent.KEYCODE_5: case KeyEvent.KEYCODE_G: case KeyEvent.KEYCODE_DPAD_RIGHT: return 4;
            case KeyEvent.KEYCODE_H: return 0;
            case KeyEvent.KEYCODE_J: return 1;
            case KeyEvent.KEYCODE_K: return 2;
            case KeyEvent.KEYCODE_L: return 3;
            case KeyEvent.KEYCODE_SEMICOLON: return 4;
        }
        return -1;
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_MENU) { if (e.getRepeatCount() == 0) game.key(-2, true); return true; }
        int l = lane(code);
        if (l >= 0) { if (e.getRepeatCount() == 0) game.key(l, true); return true; }
        return super.onKeyDown(code, e);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        int l = lane(code);
        if (l >= 0) { game.key(l, false); return true; }
        return super.onKeyUp(code, e);
    }
}
