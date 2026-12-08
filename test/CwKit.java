import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/** Tiny helpers shared by the Continue Watching tests: one PASS/FAIL line per check. */
final class CwKit {
    static int failures = 0;

    static void check(String label, boolean ok) {
        if (!ok) failures++;
        System.out.println((ok ? "PASS " : "FAIL ") + label);
    }

    static void eq(String label, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) failures++;
        System.out.println((ok ? "PASS " : "FAIL ") + label + (ok ? "" : " -> expected " + expected + ", got " + actual));
    }

    static byte[] fixture(String name) throws IOException {
        return Files.readAllBytes(new File("test/fixtures/cw/" + name).toPath());
    }

    static String text(String name) throws IOException {
        return new String(fixture(name), "UTF-8");
    }

    static void done(String what) {
        if (failures == 0) System.out.println("All " + what + " cases pass.");
        else { System.out.println(failures + " " + what + " case(s) FAILED."); System.exit(1); }
    }

    static boolean same(byte[] a, byte[] b) { return Arrays.equals(a, b); }
}
