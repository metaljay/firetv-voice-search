package com.metaljay.stremiovoice;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks what was heard against titles this household has really searched for, so a mis-heard
 * title ("Grandpa SquarePants") can be put right ("SpongeBob SquarePants") before the app is asked.
 * Pure Java, no Android classes, so it runs in the plain-Java unit tests; VoiceService does the
 * file and network work and calls these functions to decide.
 *
 * The decision, in short: words that are a known title are searched at once. Otherwise the nearest
 * known title is looked for; with none, the words are searched as heard. With one, the catalogue
 * (Cinemeta) decides, because the heard words may be a real, different title ("paddington in
 * peru" next to a known "paddington"): a real title is searched as heard, a title the catalogue
 * has never heard of is replaced by the known one, and no answer in time means as heard.
 */
public final class TitleFixer {

    /** The most titles kept; the oldest fall off the end. */
    public static final int MAX_KNOWN = 200;
    /** How long the whole catalogue check may take before the words are searched as heard. */
    public static final long LOOKUP_BUDGET_MS = 1500;

    private TitleFixer() {}

    /** One title that was searched for: its normalised form (for comparing) and the name to search and show. */
    public static final class Known {
        public final String key;
        public final String name;

        public Known(String name) {
            String n = name == null ? "" : name.replaceAll("[\\t\\r\\n]+", " ").trim();
            this.name = n;
            this.key = normalise(n);
        }
    }

    public enum Action {
        /** Search {@link Decision#search} now. */
        SEARCH,
        /** Ask the catalogue first (see {@link #resolve}). */
        CHECK
    }

    /** What to do with one press's words. */
    public static final class Decision {
        public final Action action;
        /** SEARCH: what to search. CHECK: the words as heard. */
        public final String search;
        /** CHECK: the nearest known title, and the rule that found it ("contains", "shared words", "similar"). */
        public final Known near;
        public final String rule;
        /** True when the words searched are not the words heard, so the user should be told why. */
        public final boolean corrected;
        /** A known title that was used (move it to the front of the list), or null. */
        public final Known used;
        /** A title name to add to the known list, or null. */
        public final String remember;
        /** True when the words went out as heard and may be looked up afterwards, to learn them. */
        public final boolean learn;

        Decision(Action action, String search, Known near, String rule, boolean corrected,
                 Known used, String remember, boolean learn) {
            this.action = action;
            this.search = search;
            this.near = near;
            this.rule = rule;
            this.corrected = corrected;
            this.used = used;
            this.remember = remember;
            this.learn = learn;
        }
    }

    /** What the catalogue's answer says about the heard words. */
    public enum Verdict { REAL, NOT_REAL, UNKNOWN }

    // ----- the decision -----

    /**
     * @param words   the cleaned first guess
     * @param others  the other guesses from the recogniser, cleaned the same way (may be null)
     * @param known   the known titles, newest first
     */
    public static Decision decide(String words, List<String> others, List<Known> known) {
        String w = normalise(words);
        if (w.isEmpty() || known == null || known.isEmpty()) {
            return new Decision(Action.SEARCH, words, null, null, false, null, null, !w.isEmpty());
        }
        Known exact = find(known, w);
        if (exact != null) {
            return new Decision(Action.SEARCH, exact.name, null, null, false, exact, null, false);
        }
        if (others != null) {
            for (String g : others) {
                Known k = find(known, normalise(g));
                if (k != null) {
                    return new Decision(Action.SEARCH, k.name, null, "another guess", true, k, null, false);
                }
            }
        }
        Match m = nearest(w, known);
        if (m == null) {
            return new Decision(Action.SEARCH, words, null, null, false, null, null, true);
        }
        return new Decision(Action.CHECK, words, m.known, m.rule, false, null, null, false);
    }

    /**
     * What to do once the catalogue has answered for a CHECK. names are the names of the films and
     * series it returned; complete is false if either list failed or came too late (names may be null).
     */
    public static Decision resolve(String words, Known near, String rule, List<String> names, boolean complete) {
        switch (verdict(words, names, complete)) {
            case REAL: {
                String exact = equalName(words, names);
                String remember = exact != null ? exact : words;
                return new Decision(Action.SEARCH, words, null, null, false, null, remember, false);
            }
            case NOT_REAL:
                return new Decision(Action.SEARCH, near.name, null, rule, true, near, null, false);
            default:
                return new Decision(Action.SEARCH, words, null, null, false, null, null, false);
        }
    }

    /**
     * REAL: a name equals the words, starts with them and a space, or holds every one of the words
     * ("paw patrol movie" is real next to "PAW Patrol: The Movie"; without this it would be cut back
     * to a known "PAW Patrol" and lose the word that mattered). NOT_REAL: both lists answered and none does.
     */
    public static Verdict verdict(String words, List<String> names, boolean complete) {
        String w = normalise(words);
        if (!w.isEmpty() && names != null) {
            Set<String> heard = wordSet(w);
            for (String n : names) {
                String k = normalise(n);
                if (k.equals(w) || k.startsWith(w + " ") || wordSet(k).containsAll(heard)) return Verdict.REAL;
            }
        }
        return complete && names != null ? Verdict.NOT_REAL : Verdict.UNKNOWN;
    }

    /** The catalogue's own name for the words when one equals them (the only kind that is learned), else null. */
    public static String equalName(String words, List<String> names) {
        String w = normalise(words);
        if (w.isEmpty() || names == null) return null;
        for (String n : names) {
            if (normalise(n).equals(w)) return n;
        }
        return null;
    }

    // ----- nearest known title -----

    static final class Match {
        final Known known;
        final String rule;

        Match(Known known, String rule) {
            this.known = known;
            this.rule = rule;
        }
    }

    /** The first known title (newest first) that is exactly these normalised words, or null. */
    static Known find(List<Known> known, String w) {
        if (w.isEmpty()) return null;
        for (Known k : known) {
            if (k.key.equals(w)) return k;
        }
        return null;
    }

    /** The nearest known title by the three rules in order, the newest winning among equals; null if none. */
    static Match nearest(String w, List<Known> known) {
        for (int rule = 0; rule < 3; rule++) {
            for (Known k : known) {
                if (k.key.isEmpty() || k.key.equals(w)) continue;
                // A known title that merely contains the heard words ("paw patrol" heard, "paw patrol
                // the movie" known) is not a correction: the heard words are searched as they are.
                if (containsRun(k.key, w)) continue;
                if (rule == 0 && containedWithExtras(w, k.key)) return new Match(k, "contains");
                if (rule == 1 && sharesWords(w, k.key)) return new Match(k, "shared words");
                if (rule == 2 && similar(w, k.key)) return new Match(k, "similar");
            }
        }
        return null;
    }

    /** True if inner is a whole run of whole words inside outer (or equal to it). */
    static boolean containsRun(String outer, String inner) {
        return (" " + outer + " ").contains(" " + inner + " ");
    }

    /** Rule a: the words hold the known title and more; a short single word is too risky to count. */
    static boolean containedWithExtras(String w, String k) {
        if (w.equals(k) || !containsRun(w, k)) return false;
        return k.indexOf(' ') >= 0 || letters(k) >= 5;
    }

    /** Rule b: at least half their words are shared, and the shared words are five or more letters in all. */
    static boolean sharesWords(String w, String k) {
        Set<String> a = wordSet(w);
        Set<String> b = wordSet(k);
        int shared = 0;
        int sharedLetters = 0;
        for (String x : a) {
            if (b.contains(x)) {
                shared++;
                sharedLetters += x.length();
            }
        }
        double dice = 2.0 * shared / (a.size() + b.size());
        return dice >= 0.5 && sharedLetters >= 5;
    }

    /** Rule c: whole-string likeness of at least 0.65, both at least five letters. */
    static boolean similar(String w, String k) {
        if (letters(w) < 5 || letters(k) < 5) return false;
        int longer = Math.max(w.length(), k.length());
        return 1.0 - (double) distance(w, k) / longer >= 0.65;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    private static Set<String> wordSet(String s) {
        Set<String> out = new HashSet<>();
        for (String x : s.split(" ")) if (!x.isEmpty()) out.add(x);
        return out;
    }

    private static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) != ' ') n++;
        return n;
    }

    /** The comparing form of a title: the same one the pick-list's ranking uses. */
    public static String normalise(String s) {
        return ResultRanker.normalise(s);
    }

    // ----- the list and its file -----

    /** The list with this title at the front (added if new), no repeats, at most MAX_KNOWN. */
    public static List<Known> remember(List<Known> known, String name) {
        Known k = new Known(name);
        List<Known> out = new ArrayList<>();
        if (k.key.isEmpty()) {
            if (known != null) out.addAll(known);
            return out;
        }
        out.add(k);
        if (known != null) {
            for (Known x : known) {
                if (!x.key.equals(k.key)) out.add(x);
            }
        }
        return out.size() > MAX_KNOWN ? new ArrayList<>(out.subList(0, MAX_KNOWN)) : out;
    }

    /** Moves an already-known title to the front (the list unchanged if it is not there). */
    public static List<Known> touch(List<Known> known, Known used) {
        List<Known> out = new ArrayList<>();
        if (known == null) return out;
        if (used == null) {
            out.addAll(known);
            return out;
        }
        boolean there = false;
        for (Known x : known) if (x.key.equals(used.key)) there = true;
        if (!there) {
            out.addAll(known);
            return out;
        }
        return remember(known, used.name);
    }

    /** One title per line: the normalised form, a tab, the name to show. */
    public static String format(List<Known> known) {
        StringBuilder sb = new StringBuilder();
        if (known != null) {
            int n = 0;
            for (Known k : known) {
                if (k.key.isEmpty() || n++ >= MAX_KNOWN) continue;
                sb.append(k.key).append('\t').append(k.name).append('\n');
            }
        }
        return sb.toString();
    }

    /** Reads the file's text; a damaged or odd line is skipped, repeats dropped, the cap kept. */
    public static List<Known> parse(String text) {
        List<Known> out = new ArrayList<>();
        if (text == null) return out;
        Set<String> seen = new HashSet<>();
        for (String line : text.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab <= 0 || tab == line.length() - 1) continue;
            Known k = new Known(line.substring(tab + 1));
            if (k.key.isEmpty() || !seen.add(k.key)) continue;
            out.add(k);
            if (out.size() >= MAX_KNOWN) break;
        }
        return out;
    }
}
