import com.metaljay.cw.Smile;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Smile reader/writer: round trips of the (anonymised) records recorded on the stick, and the value kinds. */
public class CwSmileTest {

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        // Recorded records: anonymised (every title and id scrambled), but with the stick's own byte layout,
        // which shares names and values (flag byte 0x01 = names shared).
        for (String f : new String[] {"row.smile", "tile.smile", "minidetails.smile", "contextmenu.smile"}) {
            byte[] raw = CwKit.fixture(f);
            Object a = Smile.decode(raw);
            byte[] enc = Smile.encode(a);
            Object b = Smile.decode(enc);
            CwKit.check(f + ": decodes", a instanceof Map);
            CwKit.check(f + ": decode, encode, decode gives the same content", Smile.same(a, b));
            CwKit.check(f + ": encode is stable (second encode gives the same bytes)", CwKit.same(enc, Smile.encode(b)));
        }
        Map<String, Object> row = (Map<String, Object>) Smile.decode(CwKit.fixture("row.smile"));
        CwKit.eq("row fixture: type", "com.amazon.mediabrowse.channel@2", row.get("type"));
        CwKit.eq("row fixture: flag", "true", ((Map<String, Object>) row.get("csChannel")).get("isContinueWatchingRow"));
        CwKit.eq("row fixture: 41 refs", 41, ((List<Object>) row.get("refs")).size());

        // Value kinds, around the edges of each encoding.
        long[] ints = {0, 1, -1, 15, 16, -16, -17, 127, 128, 65535, 2147483647L, -2147483648L, 2147483648L,
            -2147483649L, 1797938824567L, Long.MAX_VALUE, Long.MIN_VALUE};
        for (long n : ints) {
            Object back = Smile.decode(Smile.encode(Long.valueOf(n)));
            CwKit.eq("integer " + n, Long.valueOf(n), back);
        }
        double[] ds = {0.0, 1.5, -2.25, 3.141592653589793, 1e300, Double.MIN_VALUE};
        for (double d : ds) CwKit.eq("double " + d, Double.valueOf(d), Smile.decode(Smile.encode(Double.valueOf(d))));
        String[] strs = {"", "a", "abc", rep('x', 32), rep('x', 33), rep('x', 64), rep('x', 65), rep('x', 300),
            "é", "café", rep('é', 16), rep('é', 17), rep('é', 40), rep('é', 200), "日本語", "a\"b\\c\n"};
        for (String s : strs) CwKit.eq("string of " + s.length() + " chars", s, Smile.decode(Smile.encode(s)));
        CwKit.eq("true", Boolean.TRUE, Smile.decode(Smile.encode(Boolean.TRUE)));
        CwKit.eq("false", Boolean.FALSE, Smile.decode(Smile.encode(Boolean.FALSE)));
        CwKit.eq("null", null, Smile.decode(Smile.encode(null)));
        BigInteger big = new BigInteger("123456789012345678901234567890");
        CwKit.eq("big integer", big, Smile.decode(Smile.encode(big)));
        BigInteger neg = new BigInteger("-98765432109876543210987654321098");
        CwKit.eq("negative big integer", neg, Smile.decode(Smile.encode(neg)));
        for (int len : new int[] {0, 1, 6, 7, 8, 13, 14, 15, 100}) {
            byte[] bin = new byte[len];
            for (int i = 0; i < len; i++) bin[i] = (byte) (i * 37 + 11);
            CwKit.check("binary of " + len + " bytes", CwKit.same(bin, (byte[]) Smile.decode(Smile.encode(bin))));
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("a", Long.valueOf(1));
        m.put("", "empty key");
        m.put(rep('k', 70), "long key");
        m.put("clé", "unicode key");
        m.put(rep('é', 40), "long unicode key");
        List<Object> l = new ArrayList<Object>();
        l.add(null); l.add("x"); l.add(new ArrayList<Object>()); l.add(new LinkedHashMap<String, Object>());
        m.put("list", l);
        Object back = Smile.decode(Smile.encode(m));
        CwKit.check("nested object with odd keys round-trips", Smile.same(m, back));
        CwKit.eq("key order is kept", new ArrayList<String>(m.keySet()), new ArrayList<String>(((Map<String, Object>) back).keySet()));

        // Not Smile at all
        String[] bad = {"", "hello", ":)\n"};
        for (String s : bad) {
            boolean threw = false;
            try { Smile.decode(s.getBytes("UTF-8")); } catch (Smile.FormatException e) { threw = true; }
            CwKit.check("rejects a non-Smile input of " + s.length() + " chars", threw);
        }
        byte[] cut = CwKit.fixture("row.smile");
        byte[] half = java.util.Arrays.copyOf(cut, cut.length / 2);
        boolean threw = false;
        try { Smile.decode(half); } catch (Smile.FormatException e) { threw = true; } catch (RuntimeException e) { threw = false; }
        CwKit.check("rejects a record cut in half with a clear error", threw);

        CwKit.done("Smile");
    }

    static String rep(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }
}
