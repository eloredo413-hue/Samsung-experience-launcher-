package com.sehome.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Word suggestions for the toolbar, as the Samsung Experience 9 keyboard shows
 * them while typing: [what you typed] [best guess] [next guess]. Common English
 * words in order of use, plus the words you type yourself (counted, kept on the phone).
 */
final class Words {
    private static final String COMMON =
        "the to and a i you it of in is that for my on me this be have so it's with not but was are just "
        + "your do at we can if all what like get no up know about he out don't she they love one go "
        + "how now good when too i'm time will lol yes more there day really see from am back want her "
        + "think his then why him who got here been would make our need well them oh much going still "
        + "today some right should come could last over only did ok okay because people tonight off did "
        + "thank thanks very new home tomorrow work let yeah has after again were way said say an us by "
        + "even feel hope or i'll take also never something call where morning night year happy better "
        + "great nice sure first next sorry life hey hi hello please tell they're im any its every school "
        + "always man little game fun those best these other into getting things thing look give little "
        + "friends friend these doing done keep same before long text maybe talk wait week watch can't "
        + "stop help went miss bad lot shit play send sleep tired house mom dad phone guys girl boy baby "
        + "whats dont cant didn't isn't wasn't won't wouldn't couldn't shouldn't doesn't haven't aren't "
        + "you're we're that's there's what's he's she's let's i've you've i'd you'd we'll they'll "
        + "family food eat lunch dinner breakfast car drive later soon talk meet place leave left right "
        + "around away down through while many most must might since start started find found free "
        + "money buy pay job class test end finally pretty actually probably literally especially "
        + "something someone anyone everyone nothing everything anything already almost enough "
        + "together than which their would were being both each few big small old young high "
        + "hello hey hi bye goodnight good morning birthday christmas weekend monday tuesday wednesday "
        + "thursday friday saturday sunday january february march april may june july august september "
        + "october november december minute minutes hour hours days weeks months years ago early late "
        + "yesterday tonight awesome amazing beautiful cool cute funny crazy sad mad sick hungry ready "
        + "busy late open close closed sent message messages video videos picture pictures photo photos "
        + "music song songs movie movies show watch watching playing play game games phone app apps "
        + "update download samsung galaxy android google youtube email number address question answer "
        + "problem idea reason point fact part case world country city town street water coffee tea "
        + "pizza chicken store shop mall party friends brother sister mother father son daughter "
        + "wife husband boyfriend girlfriend dog cat kids kid guy people person body head hand eyes "
        + "face hair heart mind story news idea anyway though although however because unless until "
        + "whether either neither else instead maybe perhaps definitely totally exactly basically "
        + "seriously honestly hopefully usually sometimes often never always again already yet still "
        + "just only also even really very quite rather pretty so too much more less least most "
        + "hello";

    private final SharedPreferences prefs;
    private final List<String> common = new ArrayList<>();
    private final Map<String, Integer> mine = new HashMap<>();

    Words(Context c) {
        prefs = c.getSharedPreferences("words", Context.MODE_PRIVATE);
        for (String w : COMMON.split(" ")) {
            if (!w.isEmpty() && !common.contains(w)) common.add(w);
        }
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (e.getValue() instanceof Integer) mine.put(e.getKey(), (Integer) e.getValue());
        }
    }

    /** Remembers a word you finished typing. */
    void learn(String word) {
        if (word == null || word.length() < 2 || word.length() > 24) return;
        String w = word.toLowerCase();
        int n = mine.containsKey(w) ? mine.get(w) + 1 : 1;
        mine.put(w, n);
        prefs.edit().putInt(w, n).apply();
    }

    /** Three suggestions for the word being typed; "" where there is nothing to show. */
    String[] suggest(String typed) {
        String[] out = {"", "", ""};
        if (typed == null || typed.isEmpty()) return out;
        String low = typed.toLowerCase();
        List<String> found = new ArrayList<>();
        // Your own words first, most used first.
        List<Map.Entry<String, Integer>> own = new ArrayList<>(mine.entrySet());
        java.util.Collections.sort(own, new java.util.Comparator<Map.Entry<String, Integer>>() {
            @Override public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                return b.getValue() - a.getValue();
            }
        });
        for (Map.Entry<String, Integer> e : own) {
            String w = e.getKey();
            if (w.startsWith(low) && !w.equals(low) && e.getValue() >= 2 && !found.contains(w)) found.add(w);
            if (found.size() >= 2) break;
        }
        for (String w : common) {
            if (found.size() >= 2) break;
            if (w.startsWith(low) && !w.equals(low) && !found.contains(w)) found.add(w);
        }
        boolean cap = Character.isUpperCase(typed.charAt(0));
        boolean allCaps = typed.length() > 1 && typed.equals(typed.toUpperCase());
        out[0] = typed;
        for (int i = 0; i < found.size(); i++) {
            String w = found.get(i);
            if (allCaps) w = w.toUpperCase();
            else if (cap) w = Character.toUpperCase(w.charAt(0)) + w.substring(1);
            out[i + 1] = w;
        }
        // With no guesses, the typed word sits in the middle.
        if (found.isEmpty()) {
            out[1] = typed;
            out[0] = "";
        }
        return out;
    }
}
