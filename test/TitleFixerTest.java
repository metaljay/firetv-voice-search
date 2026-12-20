import com.metaljay.stremiovoice.TitleFixer;
import com.metaljay.stremiovoice.TitleFixer.Action;
import com.metaljay.stremiovoice.TitleFixer.Decision;
import com.metaljay.stremiovoice.TitleFixer.Known;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Plain-Java test runner: prints one line per case, exits non-zero if any fail. */
public class TitleFixerTest {

    private static int failures = 0;

    private static void is(String label, Object expected, Object actual) {
        boolean ok = String.valueOf(expected).equals(String.valueOf(actual));
        if (!ok) failures++;
        System.out.println((ok ? "PASS " : "FAIL ") + label + " -> " + actual + (ok ? "" : " (expected " + expected + ")"));
    }

    /** Known titles, newest first. */
    private static List<Known> known(String... names) {
        List<Known> out = new ArrayList<>();
        for (String n : names) out.add(new Known(n));
        return out;
    }

    private static final List<String> NONE = Collections.<String>emptyList();

    private static Decision decide(String words, List<Known> k) {
        return TitleFixer.decide(words, NONE, k);
    }

    /** "search:<what>" for an immediate search, "check:<known>/<rule>" when the catalogue is asked. */
    private static String show(Decision d) {
        return d.action == Action.SEARCH ? "search:" + d.search : "check:" + d.near.name + "/" + d.rule;
    }

    private static void rule(String label, String words, List<Known> k, String expected) {
        is(label, expected, show(decide(words, k)));
    }

    public static void main(String[] args) {
        List<Known> sponge = known("SpongeBob SquarePants", "Bluey", "Peppa Pig");

        // 1. A known title is searched at once.
        rule("known title, as heard", "spongebob squarepants", sponge, "search:SpongeBob SquarePants");
        rule("known title, different case and marks", "Peppa  Pig!", sponge, "search:Peppa Pig");
        is("rule 1 hit uses the known title (moves to front)", "SpongeBob SquarePants", decide("spongebob squarepants", sponge).used.name);
        is("rule 1 is not a correction", false, decide("spongebob squarepants", sponge).corrected);
        is("rule 1 learns nothing", false, decide("spongebob squarepants", sponge).learn);

        // 2. Another guess that is known wins.
        Decision two = TitleFixer.decide("grandpa pants", Arrays.asList("sponge bob", "spongebob squarepants"), sponge);
        is("second guess that is known wins", "search:SpongeBob SquarePants", show(two));
        is("... and says it corrected", true, two.corrected);
        is("... because of another guess", "another guess", two.rule);
        is("first guess beats a known second guess when it is known itself", "search:Bluey",
                show(TitleFixer.decide("bluey", Arrays.asList("spongebob squarepants"), sponge)));

        // 3a. The words hold a known title and more.
        rule("what do you mean spongebob squarepants", "what do you mean spongebob squarepants", sponge,
                "check:SpongeBob SquarePants/contains");
        rule("known single word of 5+ letters inside a phrase", "i love bluey so much", sponge, "check:Bluey/contains");
        rule("known single word under 5 letters inside a phrase", "i like bing and friends", known("Bing"), "search:i like bing and friends");
        rule("known 'up' inside a phrase", "what is up", known("Up"), "search:what is up");
        rule("known two short words inside a phrase", "i want ice age now", known("Ice Age"), "check:Ice Age/contains");
        rule("whole words only: 'bluey' is not inside 'blueyish'", "i love blueyish stuff", known("Bluey"), "search:i love blueyish stuff");

        // 3b. Half the words are shared, five letters or more in all.
        rule("grandpa squarepants", "grandpa squarepants", sponge, "check:SpongeBob SquarePants/shared words");
        rule("guinea pig is not peppa pig", "guinea pig", known("Peppa Pig"), "search:guinea pig");
        rule("shared words but under half", "the great big squarepants adventure", known("SpongeBob SquarePants"),
                "search:the great big squarepants adventure");

        // 3c. Whole-string likeness.
        rule("blooey is bluey", "blooey", sponge, "check:Bluey/similar");
        rule("short words are left alone", "blue", known("Bluey"), "search:blue");
        rule("unlike words are left alone", "frozen", sponge, "search:frozen");

        // A known title that merely contains the heard words is not a correction.
        rule("paw patrol with 'paw patrol the movie' known", "paw patrol", known("PAW Patrol: The Movie"), "search:paw patrol");
        is("... and it is learned afterwards", true, decide("paw patrol", known("PAW Patrol: The Movie")).learn);
        rule("a longer known title is skipped, a nearer one found", "paw patrol", known("Paw Patrol The Movie", "Paw Patrols"),
                "check:Paw Patrols/similar");

        // No known titles at all, or nothing near: as heard, and learn it.
        rule("empty list", "bluey", known(), "search:bluey");
        is("empty list learns", true, decide("bluey", known()).learn);
        is("nothing near learns", true, decide("frozen", sponge).learn);
        is("nothing near is no correction", false, decide("frozen", sponge).corrected);
        rule("empty words", "", sponge, "search:");
        is("empty words learns nothing", false, decide("", sponge).learn);

        // Rule order and the most recent winning.
        rule("rule a beats rule b", "grandpa spongebob squarepants",
                known("Grandpa Squarepants", "SpongeBob SquarePants"), "check:SpongeBob SquarePants/contains");
        rule("most recent wins among equals (a)", "i like paw patrol a lot", known("Paw Patrol", "Paw Patrol"),
                "check:Paw Patrol/contains");
        rule("most recent wins among equals (b)", "grandpa squarepants",
                known("Bob Squarepants", "SpongeBob SquarePants"), "check:Bob Squarepants/shared words");
        rule("most recent wins among equals (c)", "blooey", known("Bluey", "Blooy"), "check:Bluey/similar");
        rule("older wins when the newer does not fit", "blooey", known("Frozen", "Bluey"), "check:Bluey/similar");

        // 4. The catalogue decides. The answer is the names of the films and series it listed.
        List<String> peru = Arrays.asList("Paddington in Peru", "Paddington 2");
        Known paddington = new Known("Paddington");
        Decision c = TitleFixer.resolve("paddington in peru", paddington, "contains", peru, true);
        is("paddington in peru: equal name, searched as heard", "search:paddington in peru", show(c));
        is("... and remembered by the catalogue's name", "Paddington in Peru", c.remember);
        is("... not a correction", false, c.corrected);

        c = TitleFixer.resolve("love story", new Known("Toy Story"), "similar",
                Arrays.asList("Love Story the Movie", "Love Story"), true);
        is("love story: equal name wins over a starts-with name", "Love Story", c.remember);
        c = TitleFixer.resolve("love story", new Known("Toy Story"), "similar",
                Arrays.asList("Love Story: The Series", "Love Storyline"), true);
        is("love story: starts with the words + space, searched as heard", "search:love story", show(c));
        is("... remembers the heard words, not another title", "love story", c.remember);

        c = TitleFixer.resolve("frozen fever", new Known("Frozen"), "contains",
                Arrays.asList("Frozen Fever", "Frozen"), true);
        is("frozen fever: real", "search:frozen fever", show(c));

        c = TitleFixer.resolve("paw patrol movie", new Known("PAW Patrol"), "contains",
                Arrays.asList("PAW Patrol", "PAW Patrol: The Movie"), true);
        is("paw patrol movie: a name holds every heard word, searched as heard", "search:paw patrol movie", show(c));
        is("... not a correction", false, c.corrected);
        c = TitleFixer.resolve("what do you mean spongebob squarepants", new Known("SpongeBob SquarePants"), "contains",
                Arrays.asList("SpongeBob SquarePants", "The SpongeBob SquarePants Movie"), true);
        is("stray words in front: no name holds them all, the known title is searched", "search:SpongeBob SquarePants", show(c));

        c = TitleFixer.resolve("grandpa squarepants", new Known("SpongeBob SquarePants"), "shared words",
                Arrays.asList("Grandpa in My Pocket", "Grandpa's Great Escape"), true);
        is("no such name: the known title is searched", "search:SpongeBob SquarePants", show(c));
        is("... as a correction", true, c.corrected);
        is("... says which rule", "shared words", c.rule);
        is("... moves the known title to the front", "SpongeBob SquarePants", c.used.name);

        c = TitleFixer.resolve("grandpa squarepants", new Known("SpongeBob SquarePants"), "shared words",
                new ArrayList<String>(), true);
        is("both lists empty: the known title is searched", "search:SpongeBob SquarePants", show(c));
        c = TitleFixer.resolve("grandpa squarepants", new Known("SpongeBob SquarePants"), "shared words", null, false);
        is("failed answer: as heard", "search:grandpa squarepants", show(c));
        is("... and nothing remembered", null, c.remember);
        c = TitleFixer.resolve("grandpa squarepants", new Known("SpongeBob SquarePants"), "shared words",
                Arrays.asList("Something Else"), false);
        is("one list late, no match in the other: as heard", "search:grandpa squarepants", show(c));
        c = TitleFixer.resolve("paddington in peru", paddington, "contains", Arrays.asList("Paddington in Peru"), false);
        is("one list late, match in the other: real", "search:paddington in peru", show(c));

        // 5. Learning: only an equal name.
        is("equal name is learned", "Bluey", TitleFixer.equalName("bluey", Arrays.asList("Bluey: The Game", "Bluey")));
        is("starts-with name is not learned", null, TitleFixer.equalName("blue", Arrays.asList("Blue Planet")));
        is("no answer is not learned", null, TitleFixer.equalName("bluey", null));
        is("'the' is ignored in names", "The Lion King", TitleFixer.equalName("lion king", Arrays.asList("The Lion King")));

        // The list: cap and move-to-front.
        List<Known> list = new ArrayList<>();
        for (int i = 0; i < 205; i++) list = TitleFixer.remember(list, "Title " + i);
        is("list is capped at 200", 200, list.size());
        is("newest first", "Title 204", list.get(0).name);
        is("oldest kept is the 200th newest", "Title 5", list.get(199).name);
        list = TitleFixer.remember(list, "title 100");
        is("a repeat moves to the front", "title 100", list.get(0).name);
        is("... without growing the list", 200, list.size());
        is("... and without a duplicate", 1, count(list, "title 100"));
        list = TitleFixer.touch(list, new Known("Title 150"));
        is("touch moves a known title to the front", "Title 150", list.get(0).name);
        is("touch of an unknown title changes nothing", list.get(0).name,
                TitleFixer.touch(list, new Known("Not There")).get(0).name);
        is("remembering nothing changes nothing", 200, TitleFixer.remember(list, "  ").size());

        // The file.
        List<Known> round = known("SpongeBob SquarePants", "Bluey", "PAW Patrol: The Movie");
        String text = TitleFixer.format(round);
        is("format: key, tab, name", "spongebob squarepants\tSpongeBob SquarePants\n", text.split("\n")[0] + "\n");
        List<Known> back = TitleFixer.parse(text);
        is("round trip: count", 3, back.size());
        is("round trip: names and order", "[SpongeBob SquarePants, Bluey, PAW Patrol: The Movie]", names(back));
        is("round trip: keys", "paw patrol the movie", back.get(2).key);
        is("round trip of a full list", 200, TitleFixer.parse(TitleFixer.format(list)).size());
        List<Known> damaged = TitleFixer.parse("no tab here\n\t\nbluey\tBluey\n\u0000\u0001garbage\nkey\t\nfrozen\tFrozen\nBLUEY\tBluey\n\n");
        is("damaged lines are skipped, repeats dropped", "[Bluey, Frozen]", names(damaged));
        is("empty file", 0, TitleFixer.parse("").size());
        is("no file", 0, TitleFixer.parse(null).size());
        is("a name with a tab or line break cannot split a line", 1,
                TitleFixer.parse(TitleFixer.format(TitleFixer.remember(null, "Two\tParts\nHere"))).size());

        if (failures > 0) {
            System.out.println(failures + " test(s) FAILED");
            System.exit(1);
        }
        System.out.println("All title-fixer cases pass.");
    }

    private static int count(List<Known> l, String name) {
        int n = 0;
        for (Known k : l) if (k.key.equals(TitleFixer.normalise(name))) n++;
        return n;
    }

    private static String names(List<Known> l) {
        List<String> out = new ArrayList<>();
        for (Known k : l) out.add(k.name);
        return out.toString();
    }
}
