package com.sehome.classic;

import android.view.KeyEvent;

/** Host key codes (a hardware or Bluetooth keyboard) to the Linux codes the old kernels read. */
final class Keys {
    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyz";
    private static final int[] LETTER_CODES = {30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50, 49, 24, 25, 16, 19,
            31, 20, 22, 47, 17, 45, 21, 44};

    static int toLinux(int code) {
        if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) return LETTER_CODES[code - KeyEvent.KEYCODE_A];
        if (code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_9) return 2 + (code - KeyEvent.KEYCODE_1);
        switch (code) {
            case KeyEvent.KEYCODE_0: return 11;
            case KeyEvent.KEYCODE_BACK: return PhoneView.K_BACK;
            case KeyEvent.KEYCODE_MENU: return PhoneView.K_MENU;
            case KeyEvent.KEYCODE_SEARCH: return PhoneView.K_SEARCH;
            case KeyEvent.KEYCODE_MOVE_HOME: return PhoneView.K_HOME;
            case KeyEvent.KEYCODE_ESCAPE: return PhoneView.K_BACK;
            case KeyEvent.KEYCODE_DPAD_UP: return PhoneView.K_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return PhoneView.K_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return PhoneView.K_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return PhoneView.K_RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER: return PhoneView.K_CENTER;
            case KeyEvent.KEYCODE_ENTER: return PhoneView.K_ENTER;
            case KeyEvent.KEYCODE_DEL: return PhoneView.K_DEL;
            case KeyEvent.KEYCODE_SPACE: return PhoneView.K_SPACE;
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return PhoneView.K_SHIFT;
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT: return PhoneView.K_ALT;
            case KeyEvent.KEYCODE_COMMA: return PhoneView.K_COMMA;
            case KeyEvent.KEYCODE_PERIOD: return PhoneView.K_DOT;
            case KeyEvent.KEYCODE_SLASH: return PhoneView.K_SLASH;
            case KeyEvent.KEYCODE_AT: return PhoneView.K_AT;
            case KeyEvent.KEYCODE_MINUS: return 12;
            case KeyEvent.KEYCODE_EQUALS: return 13;
            case KeyEvent.KEYCODE_TAB: return 15;
            case KeyEvent.KEYCODE_SEMICOLON: return 39;
            case KeyEvent.KEYCODE_APOSTROPHE: return 40;
            case KeyEvent.KEYCODE_GRAVE: return 41;
            case KeyEvent.KEYCODE_BACKSLASH: return 43;
            case KeyEvent.KEYCODE_LEFT_BRACKET: return 26;
            case KeyEvent.KEYCODE_RIGHT_BRACKET: return 27;
            case KeyEvent.KEYCODE_CALL: return PhoneView.K_CALL;
            case KeyEvent.KEYCODE_ENDCALL: return PhoneView.K_END;
            case KeyEvent.KEYCODE_CAMERA: return PhoneView.K_CAMERA;
        }
        return 0;
    }

    private Keys() {}
}
