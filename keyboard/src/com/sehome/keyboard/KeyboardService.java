package com.sehome.keyboard;

import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/** Experience Keyboard: a Samsung Experience style keyboard. */
public class KeyboardService extends InputMethodService implements KeyboardView.Listener {
    static final String PREFS = "keyboard";

    private KeyboardView view;
    private int shift;
    private long lastShiftTap;
    private int mode; // 0 letters, 1 symbols, 2 numbers, 3 emoji
    private int symPage, emojiPage, emojiCat = 1;
    private final java.util.ArrayList<String> recent = new java.util.ArrayList<>();
    private boolean numberRow, sound, vibrate, dark, autoCap = true, doubleSpace = true;
    private boolean numericField, phoneField;

    @Override
    public View onCreateInputView() {
        view = new KeyboardView(this, this);
        loadPrefs();
        showLetters();
        return view;
    }

    private void loadPrefs() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        numberRow = p.getBoolean("number_row", true);
        sound = p.getBoolean("sound", false);
        vibrate = p.getBoolean("vibrate", true);
        dark = p.getBoolean("dark", false);
        autoCap = p.getBoolean("auto_cap", true);
        doubleSpace = p.getBoolean("double_space", true);
        if (view != null) view.setTheme(dark);
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        loadPrefs();
        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        numericField = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE
                || cls == InputType.TYPE_CLASS_DATETIME;
        phoneField = cls == InputType.TYPE_CLASS_PHONE;
        shift = 0;
        if (numericField) showNumbers(); else showLetters();
        updateEnter(info);
        updateAutoCap();
    }

    private void updateEnter(EditorInfo info) {
        if (view == null) return;
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiLine = (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if ((info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0 || multiLine) {
            view.setEnter(KeyboardView.ENTER_RETURN, null);
            return;
        }
        switch (action) {
            case EditorInfo.IME_ACTION_SEARCH: view.setEnter(KeyboardView.ENTER_SEARCH, null); break;
            case EditorInfo.IME_ACTION_GO: view.setEnter(KeyboardView.ENTER_TEXT, "Go"); break;
            case EditorInfo.IME_ACTION_SEND: view.setEnter(KeyboardView.ENTER_TEXT, "Send"); break;
            case EditorInfo.IME_ACTION_NEXT: view.setEnter(KeyboardView.ENTER_TEXT, "Next"); break;
            case EditorInfo.IME_ACTION_DONE: view.setEnter(KeyboardView.ENTER_TEXT, "Done"); break;
            default: view.setEnter(KeyboardView.ENTER_RETURN, null); break;
        }
    }

    private void showLetters() {
        mode = 0;
        if (view != null) view.setRows(Layouts.qwerty(numberRow), false);
        updateSuggestions();
    }

    private void showSymbols() {
        mode = 1;
        if (view != null) view.setRows(Layouts.symbols(symPage), false);
        updateSuggestions();
    }

    private void showNumbers() {
        mode = 2;
        if (view != null) view.setRows(Layouts.numpad(phoneField), false);
        updateSuggestions();
    }

    private void showEmoji() {
        mode = 3;
        String[] list = emojiList();
        int pages = Layouts.emojiPages(list);
        emojiPage = Math.max(0, Math.min(emojiPage, pages - 1));
        if (view != null) {
            view.setRows(Layouts.emoji(list, emojiPage, emojiCat), true);
            view.setEmojiPaging(emojiPage, pages);
            view.setSuggestions(null);
        }
    }

    private String[] emojiList() {
        return emojiCat == 0 ? recent.toArray(new String[0]) : Layouts.EMOJI_CATS[emojiCat];
    }

    private void loadRecent() {
        recent.clear();
        String s = getSharedPreferences(PREFS, MODE_PRIVATE).getString("recent_emoji", "");
        for (String e : s.split(" ")) if (!e.isEmpty()) recent.add(e);
    }

    private void addRecent(String e) {
        recent.remove(e);
        recent.add(0, e);
        while (recent.size() > Layouts.EMOJI_PER_PAGE) recent.remove(recent.size() - 1);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("recent_emoji", TextUtils.join(" ", recent)).apply();
    }

    @Override
    public boolean onEmojiSwipe(int dir) {
        if (mode != 3) return false;
        int pages = Layouts.emojiPages(emojiList());
        int next = emojiPage + dir;
        if (next < 0 || next >= pages) {
            // Past the last page, move on to the next category, like the Samsung keyboard.
            int cat = emojiCat + dir;
            if (cat < 0 || cat >= Layouts.EMOJI_CATS.length) return false;
            if (cat == 0) loadRecent();
            if (cat == 0 && recent.isEmpty()) return false;
            emojiCat = cat;
            emojiPage = dir > 0 ? 0 : Layouts.emojiPages(emojiList()) - 1;
        } else {
            emojiPage = next;
        }
        showEmoji();
        return true;
    }

    private void setShift(int s) {
        shift = s;
        if (view != null) view.setShift(s);
    }

    private void updateAutoCap() {
        if (mode != 0 || shift == 2) return;
        EditorInfo info = getCurrentInputEditorInfo();
        InputConnection ic = getCurrentInputConnection();
        int caps = 0;
        if (autoCap && ic != null && info != null && (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT) {
            caps = ic.getCursorCapsMode(info.inputType);
        }
        setShift(caps != 0 ? 1 : 0);
    }

    @Override
    public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce);
        updateAutoCap();
        updateSuggestions();
    }

    private void feedback() {
        if (vibrate && view != null) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        if (sound) {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) am.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, -1);
        }
    }

    // ------------------------------------------------------------ KeyboardView.Listener

    @Override
    public void onKey(Layouts.Key k) {
        feedback();
        InputConnection ic = getCurrentInputConnection();
        switch (k.code) {
            case Layouts.CHAR:
                if (ic == null) return;
                String t = k.text;
                if (k.isLetter() && shift > 0) t = t.toUpperCase();
                if (!k.isLetter() && mode == 0 && words != null) words.learn(currentWord());
                if (k.isSpace() && doubleSpace && mode == 0) {
                    CharSequence before = ic.getTextBeforeCursor(2, 0);
                    if (before != null && before.length() == 2 && before.charAt(1) == ' '
                            && Character.isLetterOrDigit(before.charAt(0))) {
                        ic.deleteSurroundingText(1, 0);
                        t = ". ";
                    }
                }
                ic.commitText(t, 1);
                if (mode == 3) {
                    if (emojiCat != 0) addRecent(t);
                    return;
                }
                if (shift == 1) setShift(0);
                updateAutoCap();
                return;
            case Layouts.ENTER:
                enter(ic);
                return;
            case Layouts.SYM:
                symPage = 0;
                showSymbols();
                return;
            case Layouts.ABC:
                if (numericField && mode == 3) showNumbers(); else showLetters();
                updateAutoCap();
                return;
            case Layouts.SYM_PAGE:
                symPage = 1 - symPage;
                showSymbols();
                return;
            case Layouts.SETTINGS:
                openSettings();
                return;
            case Layouts.EMOJI:
                loadRecent();
                emojiCat = recent.isEmpty() ? 1 : 0;
                emojiPage = 0;
                showEmoji();
                return;
            default:
                if (k.code <= Layouts.EMOJI_CAT && k.code > Layouts.EMOJI_CAT - Layouts.EMOJI_CATS.length) {
                    emojiCat = Layouts.EMOJI_CAT - k.code;
                    emojiPage = 0;
                    if (emojiCat == 0) loadRecent();
                    showEmoji();
                }
                break;
        }
    }

    private void enter(InputConnection ic) {
        if (ic == null) return;
        EditorInfo info = getCurrentInputEditorInfo();
        int action = info == null ? EditorInfo.IME_ACTION_NONE : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiLine = info != null && (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        boolean noAction = info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (!multiLine && !noAction && action != EditorInfo.IME_ACTION_NONE
                && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
    }

    @Override
    public void onLongPress(Layouts.Key k) {
        feedback();
        if (k.longCode == Layouts.LONG_SETTINGS) {
            openSettings();
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && k.hint != null) {
            ic.commitText(k.hint, 1);
            if (shift == 1) setShift(0);
        }
    }

    @Override
    public void onDelete() {
        feedback();
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence sel = ic.getSelectedText(0);
        if (!TextUtils.isEmpty(sel)) {
            ic.commitText("", 1);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }
        updateAutoCap();
    }

    @Override
    public void onShift() {
        feedback();
        long now = SystemClock.uptimeMillis();
        if (shift == 0) {
            setShift(1);
        } else if (shift == 1 && now - lastShiftTap < 350) {
            setShift(2);
        } else {
            setShift(0);
        }
        lastShiftTap = now;
    }

    @Override
    public void onToolbar(int button) {
        feedback();
        if (button >= KeyboardView.TB_SUGGEST && button < KeyboardView.TB_SUGGEST + 3) {
            pickSuggestion(button - KeyboardView.TB_SUGGEST);
            return;
        }
        switch (button) {
            case KeyboardView.TB_NUMBERS: // the toolbar / words switch
                wordsOff = !wordsOff;
                updateSuggestions();
                break;
            case KeyboardView.TB_EMOJI:
            case KeyboardView.TB_STICKER:
            case KeyboardView.TB_GIF:
                // Stickers and GIFs need Samsung's online service; both open the emoji panel.
                if (mode == 3) {
                    if (numericField) showNumbers(); else showLetters();
                    updateAutoCap();
                } else {
                    loadRecent();
                    emojiCat = recent.isEmpty() ? 1 : 0;
                    emojiPage = 0;
                    showEmoji();
                }
                break;
            case KeyboardView.TB_VOICE:
                startVoiceTyping();
                break;
            case KeyboardView.TB_SETTINGS:
                openSettings();
                break;
            case KeyboardView.TB_HIDE:
                requestHideSelf(0);
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------------------ word suggestions

    private Words words;
    private boolean wordsOff;

    /** The letters right before the cursor (the word being typed). */
    private String currentWord() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence before = ic.getTextBeforeCursor(32, 0);
        if (before == null) return "";
        int i = before.length();
        while (i > 0) {
            char ch = before.charAt(i - 1);
            if (Character.isLetter(ch) || ch == '\'') i--; else break;
        }
        return before.subSequence(i, before.length()).toString();
    }

    private boolean wordsAllowed() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null) return false;
        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        int var = info.inputType & InputType.TYPE_MASK_VARIATION;
        return cls == InputType.TYPE_CLASS_TEXT
                && var != InputType.TYPE_TEXT_VARIATION_PASSWORD
                && var != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                && var != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                && var != InputType.TYPE_TEXT_VARIATION_URI
                && var != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                && (info.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0;
    }

    /** SE9: the toolbar while idle, three words while a word is being typed. */
    private void updateSuggestions() {
        if (view == null) return;
        if (words == null) words = new Words(this);
        String w = mode == 0 && !wordsOff && wordsAllowed() ? currentWord() : "";
        view.setSuggestions(w.isEmpty() ? null : words.suggest(w));
    }

    private void pickSuggestion(int i) {
        InputConnection ic = getCurrentInputConnection();
        String w = currentWord();
        String[] s = words == null ? null : words.suggest(w);
        if (ic == null || s == null || i >= s.length || s[i].isEmpty()) return;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(w.length(), 0);
        ic.commitText(s[i] + " ", 1);
        ic.endBatchEdit();
        words.learn(s[i]);
        if (shift == 1) setShift(0);
        updateAutoCap();
    }

    /** Switches to a voice input method (such as Google voice typing) if one is enabled. */
    private void startVoiceTyping() {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return;
        for (android.view.inputmethod.InputMethodInfo info : imm.getEnabledInputMethodList()) {
            for (int i = 0; i < info.getSubtypeCount(); i++) {
                android.view.inputmethod.InputMethodSubtype st = info.getSubtypeAt(i);
                if ("voice".equals(st.getMode())) {
                    try {
                        switchInputMethod(info.getId(), st);
                    } catch (Exception ignored) {
                    }
                    return;
                }
            }
        }
    }

    private void openSettings() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception ignored) {
        }
    }
}
