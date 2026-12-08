package com.metaljay.cw;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reader and writer for "Smile", the binary form of JSON that the home screen app stores its
 * cached objects in. Written from the public Smile format description (Jackson's format spec) and
 * checked against the stick's own records, not from any Amazon code.
 *
 * Values are null, Boolean, Long, Double, BigInteger, String, byte[], List and Map (in order).
 * The reader understands shared names and shared values (the stick's records use them). The
 * writer never shares, which every reader accepts.
 * No Android classes, so the tests run on the Mac.
 */
public final class Smile {

    private Smile() { }

    public static final class FormatException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        FormatException(String m) { super(m); }
    }

    // ---------------------------------------------------------------- reading

    public static Object decode(byte[] b) {
        if (b == null || b.length < 5 || b[0] != ':' || b[1] != ')' || b[2] != '\n') {
            throw new FormatException("not Smile");
        }
        Reader r = new Reader(b);
        try {
            Object v = r.value();
            return v;
        } catch (IndexOutOfBoundsException e) {
            throw new FormatException("truncated Smile");
        }
    }

    private static final class Reader {
        final byte[] b;
        int i;
        final boolean shareNames, shareVals;
        final List<String> names = new ArrayList<String>();
        final List<String> vals = new ArrayList<String>();

        Reader(byte[] b) {
            this.b = b;
            int f = b[3] & 0xFF;
            shareNames = (f & 1) != 0;
            shareVals = (f & 2) != 0;
            i = 4;
        }

        int u8() { return b[i++] & 0xFF; }

        long vint() {
            long v = 0;
            while (true) {
                int c = u8();
                if ((c & 0x80) != 0) return (v << 6) | (c & 0x3F);
                v = (v << 7) | c;
            }
        }

        static long unzig(long v) { return (v >>> 1) ^ -(v & 1); }

        String take(int n, boolean ascii) {
            if (i + n > b.length) throw new FormatException("truncated Smile");
            String s = new String(b, i, n, StandardCharsets.UTF_8);
            i += n;
            return s;
        }

        String longText() {
            int j = i;
            while (b[j] != (byte) 0xFC) j++;
            String s = new String(b, i, j - i, StandardCharsets.UTF_8);
            i = j + 1;
            return s;
        }

        void addVal(String s, int rawLen) {
            if (shareVals && rawLen <= 64) {
                if (vals.size() >= 1024) vals.clear();
                vals.add(s);
            }
        }

        void addName(String s, int rawLen) {
            if (shareNames && rawLen <= 64) {
                if (names.size() >= 1024) names.clear();
                names.add(s);
            }
        }

        long bits7(int n) {
            long v = 0;
            for (int k = 0; k < n; k++) v = (v << 7) | u8();
            return v;
        }

        /** 7-bit encoded bytes: n real bytes are stored as groups of 8 septets per 7 bytes. */
        byte[] sevenBit(int n) {
            byte[] out = new byte[n];
            int o = 0;
            for (int g = 0; g < n / 7; g++) {
                long v = bits7(8);
                for (int k = 6; k >= 0; k--) { out[o++] = (byte) (v >>> (8 * k)); }
            }
            int rem = n % 7;
            if (rem > 0) {
                long v = 0;
                for (int k = 0; k < rem; k++) v = (v << 7) | u8();
                v = (v << rem) | (u8() & ((1 << rem) - 1));
                for (int k = rem - 1; k >= 0; k--) { out[o++] = (byte) (v >>> (8 * k)); }
            }
            return out;
        }

        Object value() {
            int t = u8();
            if (t >= 0x01 && t <= 0x1F) return shared(vals, t - 1);
            switch (t) {
                case 0x20: return "";
                case 0x21: return null;
                case 0x22: return Boolean.FALSE;
                case 0x23: return Boolean.TRUE;
                case 0x24: case 0x25: return Long.valueOf(unzig(vint()));
                case 0x26: {
                    int n = (int) vint();
                    return new BigInteger(sevenBit(n));
                }
                case 0x28: {
                    long v = bits7(5) & 0xFFFFFFFFL;
                    return Double.valueOf(Float.intBitsToFloat((int) v));
                }
                case 0x29: return Double.valueOf(Double.longBitsToDouble(bits7(10)));
                case 0xE0: case 0xE4: return longText();
                case 0xE8: { int n = (int) vint(); return sevenBit(n); }
                case 0xF8: {
                    List<Object> out = new ArrayList<Object>();
                    while ((b[i] & 0xFF) != 0xF9) out.add(value());
                    i++;
                    return out;
                }
                case 0xFA: {
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    while (true) {
                        String k = key();
                        if (k == null) break;
                        out.put(k, value());
                    }
                    return out;
                }
                case 0xFD: {
                    int n = (int) vint();
                    byte[] raw = Arrays.copyOfRange(b, i, i + n);
                    i += n;
                    return raw;
                }
                default:
                    break;
            }
            if (t >= 0x40 && t <= 0x5F) { int n = (t & 0x1F) + 1; String s = take(n, true); addVal(s, n); return s; }
            if (t >= 0x60 && t <= 0x7F) { int n = (t & 0x1F) + 33; String s = take(n, true); addVal(s, n); return s; }
            if (t >= 0x80 && t <= 0x9F) { int n = (t & 0x1F) + 2; String s = take(n, false); addVal(s, n); return s; }
            if (t >= 0xA0 && t <= 0xBF) { int n = (t & 0x1F) + 34; String s = take(n, false); addVal(s, n); return s; }
            if (t >= 0xC0 && t <= 0xDF) return Long.valueOf(unzig(t & 0x1F));
            if (t >= 0xEC && t <= 0xEF) return shared(vals, ((t & 0x03) << 8) | u8());
            throw new FormatException(String.format("unknown Smile value token 0x%02x", t));
        }

        String shared(List<String> list, int idx) {
            if (idx < 0 || idx >= list.size()) throw new FormatException("bad shared reference");
            return list.get(idx);
        }

        /** The next object key, or null at the end of the object. */
        String key() {
            int t = u8();
            if (t == 0xFB) return null;
            if (t == 0x20) return "";
            if (t >= 0x30 && t <= 0x33) return shared(names, ((t & 0x03) << 8) | u8());
            if (t == 0x34) return longText();
            if (t >= 0x40 && t <= 0x7F) return shared(names, t & 0x3F);
            if (t >= 0x80 && t <= 0xBF) { int n = (t & 0x3F) + 1; String s = take(n, true); addName(s, n); return s; }
            if (t >= 0xC0 && t <= 0xF7) { int n = (t - 0xC0) + 2; String s = take(n, false); addName(s, n); return s; }
            throw new FormatException(String.format("unknown Smile key token 0x%02x", t));
        }
    }

    // ---------------------------------------------------------------- writing

    public static byte[] encode(Object v) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(':'); out.write(')'); out.write('\n'); out.write(0x00);
        writeValue(out, v);
        return out.toByteArray();
    }

    private static void writeVint(ByteArrayOutputStream out, long v) {
        byte[] tmp = new byte[10];
        int n = 0;
        tmp[n++] = (byte) (0x80 | (v & 0x3F));
        v >>>= 6;
        while (v != 0) {
            tmp[n++] = (byte) (v & 0x7F);
            v >>>= 7;
        }
        for (int k = n - 1; k >= 0; k--) out.write(tmp[k]);
    }

    private static long zig(long v, int bits) {
        long z = (v << 1) ^ (v >> (bits - 1));
        return bits == 32 ? (z & 0xFFFFFFFFL) : z;
    }

    private static void writeKey(ByteArrayOutputStream out, String k) {
        byte[] kb = k.getBytes(StandardCharsets.UTF_8);
        if (kb.length == 0) { out.write(0x20); return; }
        boolean ascii = kb.length == k.length();
        if (ascii && kb.length <= 64) { out.write(0x80 + kb.length - 1); out.write(kb, 0, kb.length); return; }
        if (!ascii && kb.length >= 2 && kb.length <= 57) { out.write(0xC0 + kb.length - 2); out.write(kb, 0, kb.length); return; }
        out.write(0x34); out.write(kb, 0, kb.length); out.write(0xFC);
    }

    private static void writeString(ByteArrayOutputStream out, String s) {
        byte[] vb = s.getBytes(StandardCharsets.UTF_8);
        int n = vb.length;
        if (n == 0) { out.write(0x20); return; }
        boolean ascii = n == s.length();
        if (ascii) {
            if (n <= 32) out.write(0x40 + n - 1);
            else if (n <= 64) out.write(0x60 + n - 33);
            else { out.write(0xE0); out.write(vb, 0, n); out.write(0xFC); return; }
        } else {
            if (n <= 33) out.write(0x80 + n - 2);
            else if (n <= 65) out.write(0xA0 + n - 34);
            else { out.write(0xE4); out.write(vb, 0, n); out.write(0xFC); return; }
        }
        out.write(vb, 0, n);
    }

    @SuppressWarnings("unchecked")
    private static void writeValue(ByteArrayOutputStream out, Object v) {
        if (v == null) { out.write(0x21); return; }
        if (v instanceof Boolean) { out.write(((Boolean) v) ? 0x23 : 0x22); return; }
        if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte) {
            long n = ((Number) v).longValue();
            if (n >= -16 && n <= 15) { out.write(0xC0 + (int) zig(n, 32)); return; }
            if (n >= Integer.MIN_VALUE && n <= Integer.MAX_VALUE) { out.write(0x24); writeVint(out, zig(n, 32)); return; }
            out.write(0x25); writeVint(out, zig(n, 64));
            return;
        }
        if (v instanceof Double || v instanceof Float) {
            long q = Double.doubleToRawLongBits(((Number) v).doubleValue());
            out.write(0x29);
            for (int sh = 63; sh >= 0; sh -= 7) out.write((int) ((q >>> sh) & 0x7F));
            return;
        }
        if (v instanceof BigInteger) {
            byte[] raw = ((BigInteger) v).toByteArray();
            out.write(0x26);
            writeVint(out, raw.length);
            writeSevenBit(out, raw);
            return;
        }
        if (v instanceof String) { writeString(out, (String) v); return; }
        if (v instanceof byte[]) {
            byte[] raw = (byte[]) v;
            out.write(0xFD); writeVint(out, raw.length); out.write(raw, 0, raw.length);
            return;
        }
        if (v instanceof List) {
            out.write(0xF8);
            for (Object x : (List<Object>) v) writeValue(out, x);
            out.write(0xF9);
            return;
        }
        if (v instanceof Map) {
            out.write(0xFA);
            for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
                writeKey(out, e.getKey());
                writeValue(out, e.getValue());
            }
            out.write(0xFB);
            return;
        }
        throw new FormatException("can't write " + v.getClass().getName());
    }

    private static void writeSevenBit(ByteArrayOutputStream out, byte[] raw) {
        int n = raw.length, o = 0;
        for (int g = 0; g < n / 7; g++) {
            long v = 0;
            for (int k = 0; k < 7; k++) v = (v << 8) | (raw[o++] & 0xFF);
            for (int sh = 49; sh >= 0; sh -= 7) out.write((int) ((v >>> sh) & 0x7F));
            // 8 septets in total: the first carries the top bit
        }
        int rem = n - o;
        if (rem > 0) {
            long v = 0;
            for (int k = 0; k < rem; k++) v = (v << 8) | (raw[o++] & 0xFF);
            // rem bytes = rem*8 bits: rem septets, then rem leftover bits in the last byte
            for (int k = 0; k < rem; k++) out.write((int) ((v >>> (rem * 8 - 7 * (k + 1))) & 0x7F));
            out.write((int) (v & ((1 << rem) - 1)));
        }
    }

    // ---------------------------------------------------------------- comparing

    /** Deep equality that understands byte[] and numbers of different widths. */
    @SuppressWarnings("unchecked")
    public static boolean same(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof byte[] && b instanceof byte[]) return Arrays.equals((byte[]) a, (byte[]) b);
        if (a instanceof Map && b instanceof Map) {
            Map<String, Object> x = (Map<String, Object>) a, y = (Map<String, Object>) b;
            if (x.size() != y.size()) return false;
            java.util.Iterator<Map.Entry<String, Object>> ix = x.entrySet().iterator();
            java.util.Iterator<Map.Entry<String, Object>> iy = y.entrySet().iterator();
            while (ix.hasNext()) {
                Map.Entry<String, Object> ex = ix.next(), ey = iy.next();
                if (!ex.getKey().equals(ey.getKey()) || !same(ex.getValue(), ey.getValue())) return false;
            }
            return true;
        }
        if (a instanceof List && b instanceof List) {
            List<Object> x = (List<Object>) a, y = (List<Object>) b;
            if (x.size() != y.size()) return false;
            for (int k = 0; k < x.size(); k++) if (!same(x.get(k), y.get(k))) return false;
            return true;
        }
        if (a instanceof Number && b instanceof Number
                && !(a instanceof BigInteger) && !(b instanceof BigInteger)
                && !(a instanceof Double) && !(b instanceof Double)) {
            return ((Number) a).longValue() == ((Number) b).longValue();
        }
        return a.equals(b);
    }
}
