package com.metaljay.cw;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Draws each card's 16:9 picture on the stick (the plan is in Art): the title's background art with
 * its logo, or the title in letters, or the poster on a blurred copy of itself; "S2 E5" for an
 * episode. Saved as a small JPEG in shared storage, which is where the home screen app can read it.
 * A picture is made once (its name comes from what is on it). Root only.
 */
final class ArtComposer implements Art.Maker {

    /** Where the file is written, and the path the home screen app is given for it. */
    static final String DIR_WRITE = "/data/media/0/Documents/vs_cw";
    static final String DIR_READ = "/storage/emulated/0/Documents/vs_cw";
    static final int W = 960, H = 540;

    @Override
    public Art.Made make(WatchItem it, boolean retry) {
        if (it.title == null) return null;
        String name = Art.fileName(it), tmpName = Art.provisionalName(it);
        File out = new File(DIR_WRITE, name), provisionalFile = new File(DIR_WRITE, tmpName);
        if (out.isFile() && out.length() > 0) return new Art.Made(DIR_READ + "/" + name, false, false);
        boolean haveProvisional = provisionalFile.isFile() && provisionalFile.length() > 0;
        if (haveProvisional && !retry) return new Art.Made(DIR_READ + "/" + tmpName, true, false);

        Fetched backdrop = fetch(it.backdropUrl);
        Fetched logo = backdrop.bitmap != null ? fetch(it.logoUrl) : null;
        // the poster is only the fallback for a background that isn't there (or didn't come)
        Fetched poster = backdrop.bitmap == null ? fetch(it.posterUrl) : null;
        String plan = Art.plan(logo != null && logo.bitmap != null, backdrop.bitmap != null, poster != null && poster.bitmap != null, it.plainArt);
        if (Art.NONE.equals(plan)) {
            boolean failed = Art.FAILED.equals(backdrop.status) || (poster != null && Art.FAILED.equals(poster.status));
            return Art.nothingDrawn(haveProvisional ? DIR_READ + "/" + tmpName : null, failed);
        }
        boolean provisional = Art.provisional(backdrop.status, logo == null ? null : logo.status);
        // a plain card is provisional while a picture it could have had failed to download
        if (Art.PLAIN.equals(plan) && poster != null && Art.FAILED.equals(poster.status)) provisional = true;
        // a retry that did no better must not replace a better provisional picture (text over the
        // background art beats a poster on a blur)
        if (provisional && haveProvisional && (Art.POSTER.equals(plan) || Art.PLAIN.equals(plan))) return new Art.Made(DIR_READ + "/" + tmpName, true, true);

        Bitmap card = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(card);
        if (Art.POSTER.equals(plan)) drawPoster(c, poster.bitmap);
        else if (Art.PLAIN.equals(plan)) drawPlain(c, it.title);
        else drawBackdrop(c, backdrop.bitmap, logo == null ? null : logo.bitmap, it.title);
        String label = Art.label(it);
        if (label != null) drawLabel(c, label);

        String target = provisional ? tmpName : name;
        File dest = provisional ? provisionalFile : out;
        File dir = dest.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        File tmp = new File(dir, target + ".tmp");
        try (FileOutputStream fo = new FileOutputStream(tmp)) {
            if (!card.compress(Bitmap.CompressFormat.JPEG, 82, fo)) return null;
        } catch (java.io.IOException e) {
            tmp.delete();
            return null;
        }
        if (!tmp.renameTo(dest)) {
            tmp.delete();
            return null;
        }
        share(dir);
        share(dest);
        return new Art.Made(DIR_READ + "/" + target, provisional, true);
    }

    @Override
    public void tidy(List<WatchItem> picks) {
        Set<String> keep = new HashSet<String>();
        for (WatchItem w : picks) if (w.art != null) keep.add(new File(w.art).getName());
        File[] files = new File(DIR_WRITE).listFiles();
        if (files == null) return;
        for (File f : files) if (!keep.contains(f.getName())) f.delete();
    }

    /** Makes the file readable by every app, as shared storage files are. */
    private static void share(File f) {
        try {
            android.system.Os.chown(f.getPath(), 1023, 1023);   // media_rw, the owner of shared storage
            android.system.Os.chmod(f.getPath(), f.isDirectory() ? 0775 : 0664);
        } catch (Exception ignored) {
            // best effort
        }
    }

    private static void drawBackdrop(Canvas c, Bitmap backdrop, Bitmap logo, String title) {
        drawCover(c, backdrop);
        Paint g = new Paint();
        g.setShader(new LinearGradient(0, H * 0.35f, 0, H, 0x00000000, 0xE6000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, g);
        if (logo != null) {
            float maxW = W * 0.55f, maxH = H * 0.34f;
            float s = Math.min(maxW / logo.getWidth(), maxH / logo.getHeight());
            float w = logo.getWidth() * s, h = logo.getHeight() * s;
            c.drawBitmap(logo, null, new RectF(40, H - 36 - h, 40 + w, H - 36), new Paint(Paint.FILTER_BITMAP_FLAG));
        } else {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xFFFFFFFF);
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(58);
            p.setShadowLayer(8, 0, 2, 0xCC000000);
            List<String> lines = Art.wrap(title, 22);
            float y = H - 40 - (lines.size() - 1) * 66;
            for (String l : lines) {
                c.drawText(l, 40, y, p);
                y += 66;
            }
        }
    }

    private static void drawPlain(Canvas c, String title) {
        Paint g = new Paint();
        g.setShader(new LinearGradient(0, 0, W, H, 0xFF1B2437, 0xFF0A0F1C, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, g);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(64);
        List<String> lines = Art.wrap(title, 20);
        float y = H / 2f + 22 - (lines.size() - 1) * 40;
        for (String l : lines) {
            c.drawText(l, (W - p.measureText(l)) / 2f, y, p);
            y += 80;
        }
    }

    private static void drawPoster(Canvas c, Bitmap poster) {
        // a blurred copy: shrink hard, then stretch back out smoothly
        Bitmap tiny = Bitmap.createScaledBitmap(poster, 12, 16, true);
        drawCover(c, tiny);
        Paint dark = new Paint();
        dark.setColor(0x99000000);
        c.drawRect(0, 0, W, H, dark);
        float h = H - 40;
        float w = poster.getWidth() * (h / poster.getHeight());
        float left = (W - w) / 2f;
        c.drawBitmap(poster, null, new RectF(left, 20, left + w, 20 + h), new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    /** Scales to fill the card (cropping the overflow), centred. */
    private static void drawCover(Canvas c, Bitmap b) {
        float s = Math.max((float) W / b.getWidth(), (float) H / b.getHeight());
        float w = b.getWidth() * s, h = b.getHeight() * s;
        float l = (W - w) / 2f, t = (H - h) / 2f;
        c.drawBitmap(b, null, new RectF(l, t, l + w, t + h), new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    private static void drawLabel(Canvas c, String label) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(34);
        float tw = p.measureText(label);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0xCC000000);
        c.drawRoundRect(new RectF(24, 24, 24 + tw + 36, 24 + 54), 14, 14, bg);
        p.setColor(0xFFFFFFFF);
        c.drawText(label, 42, 24 + 39, p);
    }

    /** What a download gave: the picture, or why not (Art.MISSING: it isn't there; Art.FAILED: try again later). */
    static final class Fetched {
        final Bitmap bitmap;
        final String status;
        Fetched(Bitmap bitmap, String status) { this.bitmap = bitmap; this.status = status; }
    }

    /**
     * Downloads a picture (https only, size-limited, decoded near the card's own width). 404 and 410
     * mean it isn't there (final); a time-out, any other answer or a damaged file means "failed".
     * No address at all counts as missing.
     */
    static Fetched fetch(String url) {
        // https only, except that TiviMate's channel logos come from whatever host the list names (http too);
        // the picture is only drawn into our own file, never passed on as an address
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return new Fetched(null, Art.MISSING);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(8000);
            int code = conn.getResponseCode();
            if (code == 404 || code == 410) return new Fetched(null, Art.MISSING);
            if (code != 200) return new Fetched(null, Art.FAILED);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 4 * 1024 * 1024) return new Fetched(null, Art.FAILED);
                }
            }
            byte[] data = bo.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / W);   // by the larger side: a very tall picture must not fill the memory
            o.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            return new Fetched(b, b == null ? Art.FAILED : Art.OK);
        } catch (Exception e) {
            return new Fetched(null, Art.FAILED);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
