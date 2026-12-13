import com.metaljay.stremiovoice.LogUpload;

/** Plain-Java test runner for the pure parts of LogUpload (no network): prints one line per case, exits non-zero if any fail. */
public class LogUploadTest {

    private static int failures = 0;

    private static void check(String label, boolean ok, String detail) {
        if (!ok) failures++;
        System.out.println((ok ? "PASS " : "FAIL ") + label + (detail.isEmpty() ? "" : " -> " + detail));
    }

    private static void same(String label, String expected, String actual) {
        check(label, expected.equals(actual), "\"" + actual + "\"" + (expected.equals(actual) ? "" : " (expected \"" + expected + "\")"));
    }

    public static void main(String[] args) throws Exception {
        // ----- form encoding -----
        String form = LogUpload.formBody("a&b=c%d\nline 2 é 😀", 14, "Voice Search log");
        check("form has the three fields", form.startsWith("content=") && form.contains("&expiry_days=14&")
                && form.endsWith("&title=Voice+Search+log"), form);
        String content = form.substring("content=".length(), form.indexOf("&expiry_days="));
        same("awkward text is encoded", "a%26b%3Dc%25d%0Aline+2+%C3%A9+%F0%9F%98%80", content);
        check("no raw ampersand, equals, percent or newline inside the content", content.indexOf('&') < 0
                && content.indexOf('=') < 0 && content.indexOf('\n') < 0 && !content.contains("%d\n"), content);
        same("empty content still makes a form", "content=&expiry_days=1&title=t", LogUpload.formBody("", 1, "t"));
        same("null content is treated as empty", "content=&expiry_days=1&title=t", LogUpload.formBody(null, 1, "t"));

        // ----- the id -----
        same("id from a dpaste link", "AB12CD34", LogUpload.idFrom("https://dpaste.com/AB12CD34"));
        same("id from a link with a newline after it", "AB12CD34", LogUpload.idFrom("https://dpaste.com/AB12CD34\n"));
        same("id from a link with spaces around it", "x9", LogUpload.idFrom("  https://dpaste.com/x9  "));
        check("not dpaste.com", LogUpload.idFrom("https://evil.example/AB12CD34") == null, "");
        check("a look-alike host", LogUpload.idFrom("https://dpaste.com.evil.example/AB12CD34") == null, "");
        check("a look-alike with @", LogUpload.idFrom("https://dpaste.com@evil.example/AB12CD34") == null, "");
        check("plain http", LogUpload.idFrom("http://dpaste.com/AB12CD34") == null, "");
        check("odd characters", LogUpload.idFrom("https://dpaste.com/AB12-CD") == null, "");
        check("a script in the id", LogUpload.idFrom("https://dpaste.com/<script>") == null, "");
        check("a path after the id", LogUpload.idFrom("https://dpaste.com/AB12CD34/extra") == null, "");
        check("an extension after the id", LogUpload.idFrom("https://dpaste.com/AB12CD34.txt") == null, "");
        check("a query after the id", LogUpload.idFrom("https://dpaste.com/AB12CD34?x=1") == null, "");
        check("an empty id", LogUpload.idFrom("https://dpaste.com/") == null, "");
        check("an id that is far too long", LogUpload.idFrom("https://dpaste.com/" + "A".repeat(100)) == null, "");
        check("null", LogUpload.idFrom(null) == null, "");
        check("empty", LogUpload.idFrom("") == null, "");

        // ----- reading the response -----
        LogUpload.Result r = LogUpload.read(201, "https://dpaste.com/AB12CD34", "https://dpaste.com/AB12CD34\n");
        check("201 with a Location", r.id != null && r.id.equals("AB12CD34") && r.why == null, String.valueOf(r.id));
        r = LogUpload.read(201, null, "https://dpaste.com/ZZ99\n");
        check("201 with the link only in the body", "ZZ99".equals(r.id) && r.why == null, String.valueOf(r.id));
        r = LogUpload.read(201, "", "https://dpaste.com/ZZ99");
        check("201 with an empty Location uses the body", "ZZ99".equals(r.id), String.valueOf(r.id));
        r = LogUpload.read(201, "https://evil.example/ZZ99", "https://dpaste.com/ZZ99");
        check("201 with a Location off dpaste.com is rejected, whatever the body says", r.id == null && r.why != null, String.valueOf(r.why));
        r = LogUpload.read(201, null, "https://evil.example/ZZ99");
        check("201 with a body link off dpaste.com is rejected", r.id == null && r.why != null, String.valueOf(r.why));
        r = LogUpload.read(201, null, "<html>oops</html>");
        check("201 with no link at all is rejected", r.id == null && r.why != null, String.valueOf(r.why));
        r = LogUpload.read(201, "https://dpaste.com/AB-12", "");
        check("201 with an odd id is rejected", r.id == null && r.why != null, String.valueOf(r.why));
        r = LogUpload.read(400, null, "bad request");
        check("400 fails with a short reason", r.id == null && r.why != null && r.why.contains("400") && r.why.length() < 80, String.valueOf(r.why));
        r = LogUpload.read(429, null, "slow down");
        check("429 says to try again", r.id == null && r.why != null && r.why.contains("try again") && r.why.length() < 80, String.valueOf(r.why));
        r = LogUpload.read(500, null, "");
        check("500 fails with a short reason", r.id == null && r.why != null && r.why.contains("500") && r.why.length() < 80, String.valueOf(r.why));
        r = LogUpload.read(200, "https://dpaste.com/AB12CD34", "https://dpaste.com/AB12CD34");
        check("only 201 is success", r.id == null && r.why != null, String.valueOf(r.why));
        r = LogUpload.read(400, "https://dpaste.com/AB12CD34", "https://dpaste.com/AB12CD34");
        check("an error status never succeeds, even with a link", r.id == null && r.why != null, String.valueOf(r.why));
        check("the reasons don't end with a full stop (the screen adds one)", !LogUpload.read(500, null, "").why.endsWith("."), "");
        check("the reasons have no line break", LogUpload.read(500, null, "").why.indexOf('\n') < 0, "");

        // ----- the addresses -----
        same("page address", "https://metaljay.github.io/firetv-voice-search/log/#AB12CD34",
                LogUpload.pageAddress("https://metaljay.github.io/firetv-voice-search/log/#", "AB12CD34"));
        same("short link for the screen", "dpaste.com/AB12CD34", LogUpload.shortLink("AB12CD34"));
        same("the paste link", "https://dpaste.com/AB12CD34", LogUpload.pasteLink("AB12CD34"));
        check("the upload address is dpaste.com's API over https", LogUpload.API_URL.equals("https://dpaste.com/api/v2/"), LogUpload.API_URL);
        check("the cap is a sensible number", LogUpload.UPLOAD_MAX > 100000 && LogUpload.UPLOAD_MAX <= 1000000, String.valueOf(LogUpload.UPLOAD_MAX));

        System.out.println(failures == 0 ? "All log upload cases pass." : failures + " log upload case(s) FAILED.");
        System.exit(failures == 0 ? 0 : 1);
    }
}
