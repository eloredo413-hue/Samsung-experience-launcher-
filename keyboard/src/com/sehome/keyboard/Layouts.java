package com.sehome.keyboard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Key rows for each keyboard page, laid out like the Samsung Experience keyboard. */
final class Layouts {
    static final int CHAR = 0, SHIFT = -1, SYM = -2, ABC = -3, ENTER = -4, DEL = -5,
            SYM_PAGE = -6, EMOJI_PREV = -8, EMOJI_NEXT = -9, SETTINGS = -10, EMOJI = -11,
            EMOJI_CAT = -20 /* -20 .. -28: category i is EMOJI_CAT - i */, SPACER = -99;
    static final int LONG_SETTINGS = 1;

    static final class Key {
        final String label, text, hint;
        final int code;
        final float weight;
        int longCode;
        boolean selected;
        /** False when the hint is only for holding the key (SE9 shows none with the number row on). */
        boolean showHint = true;
        float x, y, w, h;

        Key(String label, String text, String hint, int code, float weight) {
            this.label = label;
            this.text = text;
            this.hint = hint;
            this.code = code;
            this.weight = weight;
        }

        boolean isSpace() { return code == CHAR && " ".equals(text); }
        boolean isLetter() { return code == CHAR && text != null && text.length() == 1 && Character.isLetter(text.charAt(0)); }
        boolean contains(float px, float py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }

    static Key ch(String c, String hint) { return new Key(c, c, hint, CHAR, 1); }
    static Key ch(String c, String hint, float w) { return new Key(c, c, hint, CHAR, w); }
    static Key fn(int code, String label, float w) { return new Key(label, null, null, code, w); }
    static Key space(float w) { return new Key("", " ", null, CHAR, w); }
    static Key spacer(float w) { return new Key("", null, null, SPACER, w); }

    private static List<Key> chars(String chars, String hints) {
        List<Key> row = new ArrayList<>();
        int[] cs = chars.codePoints().toArray();
        int[] hs = hints == null ? null : hints.codePoints().toArray();
        for (int i = 0; i < cs.length; i++) {
            String hint = hs != null && i < hs.length && hs[i] != ' ' ? new String(Character.toChars(hs[i])) : null;
            row.add(ch(new String(Character.toChars(cs[i])), hint));
        }
        return row;
    }

    /**
     * Bottom row as on the Samsung Experience 9 keyboard:
     * [!#1] [,] [ English (US) ] [.] [enter]; emoji and settings live in the toolbar.
     */
    private static List<Key> bottomRow(int switchCode, String switchLabel) {
        return new ArrayList<>(Arrays.asList(
                fn(switchCode, switchLabel, 1.5f), ch(",", null), space(5f), ch(".", null),
                fn(ENTER, "", 1.5f)));
    }

    static List<List<Key>> qwerty(boolean numberRow) {
        List<List<Key>> rows = new ArrayList<>();
        // Every letter shows the symbol you get by holding it, like the Samsung Experience keyboard.
        if (numberRow) rows.add(chars("1234567890", null));
        rows.add(chars("qwertyuiop", numberRow ? "+×÷=/_<>[]" : "1234567890"));
        List<Key> home = chars("asdfghjkl", "!@#$%&*()");
        home.add(0, spacer(0.5f));
        home.add(spacer(0.5f));
        rows.add(home);
        List<Key> bottom = chars("zxcvbnm", "-'\":;,?");
        bottom.add(0, fn(SHIFT, "", 1.5f));
        bottom.add(fn(DEL, "", 1.5f));
        rows.add(bottom);
        // Hold a letter for its symbol. SE9 draws these only when there is no number row.
        if (numberRow) {
            for (List<Key> row : rows) for (Key k : row) k.showHint = false;
        }
        rows.add(bottomRow(SYM, "!#1"));
        return rows;
    }

    static List<List<Key>> symbols(int page) {
        List<List<Key>> rows = new ArrayList<>();
        List<Key> fourth;
        if (page == 0) {
            rows.add(chars("1234567890", null));
            rows.add(chars("+×÷=/_<>[]", null));
            rows.add(chars("!@#$%^&*()", null));
            fourth = chars("-'\":;,?", null);
            fourth.add(0, fn(SYM_PAGE, "1/2", 1.5f));
        } else {
            rows.add(chars("1234567890", null));
            rows.add(chars("`~\\|{}€£¥₩", null));
            rows.add(chars("°•○●□■♤♡◇♧", null));
            fourth = chars("☆▪¤《》¡¿", null);
            fourth.add(0, fn(SYM_PAGE, "2/2", 1.5f));
        }
        fourth.add(fn(DEL, "", 1.5f));
        rows.add(fourth);
        rows.add(bottomRow(ABC, "ABC"));
        return rows;
    }

    static List<List<Key>> numpad(boolean phone) {
        List<List<Key>> rows = new ArrayList<>();
        rows.add(new ArrayList<>(Arrays.asList(ch("1", null, 2.5f), ch("2", null, 2.5f), ch("3", null, 2.5f), ch("-", null, 2.5f))));
        rows.add(new ArrayList<>(Arrays.asList(ch("4", null, 2.5f), ch("5", null, 2.5f), ch("6", null, 2.5f), space(2.5f))));
        rows.add(new ArrayList<>(Arrays.asList(ch("7", null, 2.5f), ch("8", null, 2.5f), ch("9", null, 2.5f), fn(DEL, "", 2.5f))));
        rows.add(new ArrayList<>(Arrays.asList(
                ch(phone ? "*" : ",", phone ? "#" : null, 2.5f),
                ch("0", phone ? "+" : null, 2.5f),
                ch(phone ? "#" : ".", null, 2.5f),
                fn(ENTER, "", 2.5f))));
        return rows;
    }

    /** Emoji by category, in the order of the Samsung Experience emoji bar (category 0 = recent). */
    static final String[][] EMOJI_CATS = {
        {},
        split("😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🤩 🥳 😏 "
            + "😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭 🤫 🤥 😶 😐 "
            + "😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 👹 👺 🤡 💩 👻 💀 👽 "
            + "🤖 🎃 😺 😸 😹 😻 😼 😽 🙀 😿 😾 👋 🤚 ✋ 🖖 👌 🤏 ✌ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝ 👍 👎 ✊ 👊 🤛 "
            + "🤜 👏 🙌 👐 🤲 🙏 💪 👀 👶 🧒 👦 👧 🧑 👨 👩 🧓 👴 👵 💏 💑 👪"),
        split("🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐒 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 "
            + "🐛 🦋 🐌 🐞 🐜 🕷 🐢 🐍 🦎 🐙 🦑 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🐘 🦏 🐪 🐫 🦒 🐃 🐂 🐄 "
            + "🐎 🐖 🐏 🐑 🐐 🦌 🐕 🐩 🐈 🐓 🦃 🕊 🐇 🐁 🐀 🐿 🐾 🐉 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘ 🍀 🎍 🎋 🍃 🍂 🍁 "
            + "🍄 🌾 💐 🌷 🌹 🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌜 🌚 🌕 🌙 🌎 🌍 🌏 💫 ⭐ 🌟 ✨ ⚡ 🔥 💥 ☄ ☀ 🌤 ⛅ 🌥 "
            + "🌦 🌈 ☁ 🌧 ⛈ 🌩 🌨 ❄ ☃ ⛄ 🌬 💨 💧 💦 ☔ 🌊"),
        split("🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍈 🍒 🍑 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥒 🌶 🌽 🥕 🥔 🍠 🥐 🍞 🥖 🥨 🧀 🥚 🍳 "
            + "🥞 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🥘 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🥠 🍢 🍡 🍧 🍨 🍦 "
            + "🥧 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🌰 🥜 🍯 🥛 🍼 ☕ 🍵 🥤 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🍾 🥄 🍴 🍽 🥣 🥡"),
        split("⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥅 🏒 🏑 🏏 ⛳ 🏹 🎣 🥊 🥋 🎽 ⛸ 🥌 🛷 🎿 ⛷ 🏂 🏋 🤼 🤸 ⛹ 🤺 🤾 "
            + "🏌 🏇 🧘 🏄 🏊 🤽 🚣 🧗 🚵 🚴 🏆 🥇 🥈 🥉 🏅 🎖 🏵 🎗 🎫 🎟 🎪 🤹 🎭 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 "
            + "🎸 🎻 🎲 🎯 🎳 🎮 🎰"),
        split("🌍 🌎 🌏 🌐 🗺 🗾 🏔 ⛰ 🌋 🗻 🏕 🏖 🏜 🏝 🏞 🏟 🏛 🏗 🏘 🏚 🏠 🏡 🏢 🏣 🏤 🏥 🏦 🏨 🏩 🏪 🏫 🏬 "
            + "🏭 🏯 🏰 💒 🗼 🗽 ⛪ 🕌 🕍 ⛩ 🕋 ⛲ ⛺ 🌁 🌃 🏙 🌄 🌅 🌆 🌇 🌉 🎠 🎡 🎢 💈 🚂 🚃 🚄 🚅 🚆 🚇 🚈 "
            + "🚉 🚊 🚝 🚞 🚋 🚌 🚍 🚎 🚐 🚑 🚒 🚓 🚔 🚕 🚖 🚗 🚘 🚙 🚚 🚛 🚜 🏎 🏍 🛵 🚲 🛴 🚏 🛣 🛤 ⛽ 🚨 🚥 "
            + "🚦 🚧 ⚓ ⛵ 🛶 🚤 🛳 ⛴ 🛥 🚢 ✈ 🛩 🛫 🛬 💺 🚁 🚟 🚠 🚡 🛰 🚀"),
        split("⌚ 📱 📲 💻 ⌨ 🖥 🖨 🖱 🖲 🕹 🗜 💽 💾 💿 📀 📼 📷 📸 📹 🎥 📽 🎞 📞 ☎ 📟 📠 📺 📻 🎙 🎚 🎛 ⏱ "
            + "⏲ ⏰ 🕰 ⌛ ⏳ 📡 🔋 🔌 💡 🔦 🕯 🗑 🛢 💸 💵 💴 💶 💷 💰 💳 💎 ⚖ 🔧 🔨 ⚒ 🛠 ⛏ 🔩 ⚙ ⛓ 🔫 💣 "
            + "🔪 🗡 ⚔ 🛡 🚬 ⚰ ⚱ 🏺 🔮 📿 💈 ⚗ 🔭 🔬 🕳 💊 💉 🌡 🚽 🚰 🚿 🛁 🛀 🛎 🔑 🗝 🚪 🛋 🛏 🛌 🖼 🛍 "
            + "🛒 🎁 🎈 🎏 🎀 🎊 🎉 🎎 🏮 🎐 ✉ 📩 📨 📧 💌 📥 📤 📦 🏷 📪 📫 📬 📭 📮 📯 📜 📃 📄 📑 📊 📈 📉"),
        split("❤ 🧡 💛 💚 💙 💜 🖤 💔 ❣ 💕 💞 💓 💗 💖 💘 💝 💟 ☮ ✝ ☪ 🕉 ☸ ✡ 🔯 🕎 ☯ ☦ 🛐 ⛎ ♈ ♉ ♊ "
            + "♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ 🆔 ⚛ 🉑 ☢ ☣ 📴 📳 🈶 🈚 🈸 🈺 🈷 ✴ 🆚 💮 🉐 ㊙ ㊗ 🈴 🈵 🈹 🈲 🅰 🅱 🆎 "
            + "🆑 🅾 🆘 ❌ ⭕ 🛑 ⛔ 📛 🚫 💯 💢 ♨ 🚷 🚯 🚳 🚱 🔞 📵 🚭 ❗ ❕ ❓ ❔ ‼ ⁉ 🔅 🔆 〽 ⚠ 🚸 🔱 ⚜ "
            + "🔰 ♻ ✅ 🈯 💹 ❇ ✳ ❎ 🌐 💠 Ⓜ 🌀 💤 🏧 🚾 ♿ 🅿 🈳 🈂 🛂 🛃 🛄 🛅 🚹 🚺 🚼 🚻 🚮 🎦 📶 🈁 🔣"),
        split("🏳 🏴 🏁 🚩 🏳️‍🌈 🇺🇸 🇬🇧 🇨🇦 🇲🇽 🇧🇷 🇦🇷 🇫🇷 🇩🇪 🇮🇹 🇪🇸 🇵🇹 🇳🇱 🇧🇪 🇨🇭 🇦🇹 🇸🇪 🇳🇴 🇩🇰 🇫🇮 🇮🇪 🇵🇱 🇷🇺 🇺🇦 🇹🇷 🇬🇷 🇮🇱 🇪🇬 "
            + "🇿🇦 🇳🇬 🇰🇪 🇮🇳 🇵🇰 🇨🇳 🇯🇵 🇰🇷 🇹🇼 🇭🇰 🇸🇬 🇲🇾 🇮🇩 🇹🇭 🇻🇳 🇵🇭 🇦🇺 🇳🇿 🇨🇴 🇨🇱 🇵🇪 🇻🇪 🇨🇺 🇯🇲 🇵🇷 🇩🇴 🇸🇦 🇦🇪"),
    };
    static final int EMOJI_COLS = 7, EMOJI_ROWS = 4, EMOJI_PER_PAGE = EMOJI_COLS * EMOJI_ROWS;

    private static String[] split(String s) {
        return s.split(" ");
    }

    static int emojiPages(String[] list) {
        return Math.max(1, (list.length + EMOJI_PER_PAGE - 1) / EMOJI_PER_PAGE);
    }

    /** 7 x 4 emoji, then the category bar: [keyboard] [recent] [smileys] ... [flags] [delete]. */
    static List<List<Key>> emoji(String[] list, int page, int category) {
        List<List<Key>> rows = new ArrayList<>();
        int start = page * EMOJI_PER_PAGE;
        for (int r = 0; r < EMOJI_ROWS; r++) {
            List<Key> row = new ArrayList<>();
            for (int c = 0; c < EMOJI_COLS; c++) {
                int i = start + r * EMOJI_COLS + c;
                row.add(i < list.length ? ch(list[i], null) : spacer(1));
            }
            rows.add(row);
        }
        List<Key> bar = new ArrayList<>();
        bar.add(fn(ABC, "", 1.3f));
        for (int i = 0; i < EMOJI_CATS.length; i++) {
            Key k = fn(EMOJI_CAT - i, "", 1);
            k.selected = i == category;
            bar.add(k);
        }
        bar.add(fn(DEL, "", 1.3f));
        rows.add(bar);
        return rows;
    }

    private Layouts() { }
}
