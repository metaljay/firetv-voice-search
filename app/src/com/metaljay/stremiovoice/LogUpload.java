package com.metaljay.stremiovoice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Uploads the Help screen's log to dpaste.com (no account or key; the paste deletes itself after
 * {@link #EXPIRY_DAYS} days) and works out the link to show. The parts that need no network (the form,
 * reading dpaste's answer, checking the id, building addresses) are plain static methods so the
 * plain-Java tests cover them. dpaste's terms ask for an app name in each request and at most one
 * request a second; the screen uploads once per visit.
 */
public final class LogUpload {

    public static final String API_URL = "https://dpaste.com/api/v2/";
    public static final int EXPIRY_DAYS = 14;
    /** Most characters sent. dpaste took a 1 MB test paste (13 Dec 2026); this leaves a wide margin under that. */
    public static final int UPLOAD_MAX = 700000;

    private static final String PASTE_BASE = "https://dpaste.com/";
    private static final String USER_AGENT = "FireTV-VoiceSearch";
    private static final int TIMEOUT_MS = 15000;
    private static final int MAX_REPLY_BYTES = 4096;
    /** The id dpaste gives is letters and digits; anything else is refused, so no other address is ever built. */
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9]{1,32}");

    private LogUpload() {}

    /** What came of an upload: the paste's id, or why not (a short phrase for "Couldn't upload the log: ..."). */
    public static final class Result {
        public final String id;
        public final String why;

        Result(String id, String why) {
            this.id = id;
            this.why = why;
        }
    }

    /** The form dpaste's API takes. */
    public static String formBody(String content, int expiryDays, String title) {
        return "content=" + enc(content == null ? "" : content) + "&expiry_days=" + expiryDays + "&title=" + enc(title);
    }

    /** "AB12CD34" from "https://dpaste.com/AB12CD34" (surrounding white space allowed); null for anything else. */
    public static String idFrom(String link) {
        if (link == null) return null;
        String t = link.trim();
        if (!t.startsWith(PASTE_BASE)) return null;
        String id = t.substring(PASTE_BASE.length());
        return ID.matcher(id).matches() ? id : null;
    }

    /**
     * Reads dpaste's answer. Success is HTTP 201 with the link in the Location header, or, when that is
     * missing or empty, in the body. A link that is not https://dpaste.com/ plus an id is refused.
     */
    public static Result read(int status, String location, String body) {
        if (status == 201) {
            boolean haveLocation = location != null && !location.trim().isEmpty();
            String id = idFrom(haveLocation ? location : body);
            return id != null ? new Result(id, null) : new Result(null, "dpaste.com's reply wasn't understood");
        }
        if (status == 429) return new Result(null, "dpaste.com says too many uploads, try again in a minute");
        if (status >= 500) return new Result(null, "dpaste.com isn't working right now (HTTP " + status + ")");
        return new Result(null, "dpaste.com didn't accept the log (HTTP " + status + ")");
    }

    /** The address the QR code holds: the page beside this project plus the id (pageBase ends with "#"). */
    public static String pageAddress(String pageBase, String id) {
        return pageBase + id;
    }

    /** "dpaste.com/AB12CD34", to print beside the code. */
    public static String shortLink(String id) {
        return "dpaste.com/" + id;
    }

    /** "https://dpaste.com/AB12CD34". */
    public static String pasteLink(String id) {
        return PASTE_BASE + id;
    }

    /** Uploads the text. Blocks, so never call it on the main thread. Never throws: a failure is in the result. */
    public static Result upload(String text, String title) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(API_URL).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            byte[] form = formBody(text, EXPIRY_DAYS, title).getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(form.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(form);
            }
            int status = c.getResponseCode();
            return read(status, c.getHeaderField("Location"), status == 201 ? body(c) : "");
        } catch (UnknownHostException e) {
            return new Result(null, "no internet connection");
        } catch (SocketTimeoutException e) {
            return new Result(null, "dpaste.com took too long to answer");
        } catch (IOException | RuntimeException e) {
            return new Result(null, "couldn't reach dpaste.com");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String body(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0 && bytes.size() < MAX_REPLY_BYTES) bytes.write(buf, 0, n);
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e); // UTF-8 is always there
        }
    }
}
