package com.metaljay.stremiovoice;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.nayuki.qrcodegen.QrCode;

/**
 * "Help" (the settings link): uploads the redacted log to dpaste.com as soon as it opens (once per
 * visit) and shows a QR code for a small page that gives the phone the link to paste into GitHub.
 * If the upload fails the screen shows a code that opens a new issue with a trimmed log instead.
 * The wording on the screen is fixed text agreed with the owner.
 */
public class ReportActivity extends Activity {

    private static final int BODY_MAX = 50000;
    private static final int QR_URL_MAX = 1400; // a QR code can't carry much more than this and still scan from a sofa
    private static final int LOG_LINES = 1500;
    private static final int KB_LOG_MAX = 300000; // bytes read from each of kb.log.1 and kb.log (beta builds only)

    private LinearLayout content;
    private boolean working = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ChooserActivity.BACKGROUND);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(96), dp(28), dp(96), dp(24));
        scroll.addView(content);
        setContentView(scroll);
        startUpload(); // one upload per visit to Help
    }

    // ----- the screens -----

    private void reset() {
        content.removeAllViews();
        TextView title = text("Help", 34, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title);
    }

    private void showMessage(String headline, String detail) {
        reset();
        TextView h = text(headline, 28, ChooserActivity.ACCENT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, dp(16), 0, dp(6));
        content.addView(h);
        if (detail != null) content.addView(text(detail, 19, ChooserActivity.GREY));
    }

    private void showDone(String headline, String detail) {
        showMessage(headline, detail);
        View done = button("Done", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        ((LinearLayout.LayoutParams) done.getLayoutParams()).topMargin = dp(20);
        content.addView(done);
        done.requestFocus();
    }

    /**
     * The QR code with words and an address beside it. The paste's page address when the upload worked
     * (why == null), otherwise the new-issue address with a trimmed log and the reason it failed.
     */
    private void showCode(String url, String headline, String[] lines, String address) {
        reset();
        QrCode qr = null;
        try {
            qr = QrCode.encodeText(url, QrCode.Ecc.LOW);
        } catch (RuntimeException e) {
            Log.w(VoiceService.TAG, "report: QR code didn't fit", e);
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);
        content.addView(row);
        if (qr != null) {
            row.addView(new QrView(this, qr), new LinearLayout.LayoutParams(dp(340), dp(340)));
        }
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(dp(32), 0, 0, 0);
        row.addView(side, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView h = text(headline, 24, ChooserActivity.ACCENT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        side.addView(h);
        for (String line : lines) {
            TextView t = text(line, 18, ChooserActivity.GREY);
            t.setPadding(0, dp(8), 0, 0);
            side.addView(t);
        }
        TextView addr = text(address, 20, Color.WHITE);
        addr.setPadding(0, dp(10), 0, 0);
        side.addView(addr);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(20), 0, 0);
        View done = button("Done", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        buttons.addView(done);
        if (Beta.ON) {
            View save = button("Save log", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    saveLog();
                }
            });
            ((LinearLayout.LayoutParams) save.getLayoutParams()).leftMargin = dp(16);
            buttons.addView(save);
        }
        side.addView(buttons);
        done.requestFocus();
    }

    private void showUploaded(String id) {
        showCode(LogUpload.pageAddress(ReportSender.LOG_PAGE, id), "Problem or bug? Scan to share your log.",
                new String[] {
                    "Personal details are taken out. It does include what you said to the remote.",
                    "Paste the link into a GitHub issue or comment. The log deletes itself after "
                            + LogUpload.EXPIRY_DAYS + " days.",
                }, LogUpload.shortLink(id));
    }

    private void showFallback(String why, String title, String body) {
        showCode(ReportBuilder.fallbackUrl(ReportSender.REPORT_REPO, title, body, QR_URL_MAX),
                "Couldn't upload the log: " + why + ".",
                new String[] {
                    "Point your phone's camera at the code. GitHub opens a new issue with the report filled in "
                            + "(shortened to fit). Sign in to your own GitHub account, check it, then tap Submit new issue.",
                }, ReportBuilder.shortAddress(ReportSender.REPORT_REPO));
    }

    // ----- saving the log (beta only) -----

    /** Asks the add-on to write the redacted log to Download/voice-search-log.txt, then says how it went. */
    private void saveLog() {
        if (working) return;
        working = true;
        showMessage("Saving the log\u2026", "This can take up to ten seconds.");
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String problem;
                try {
                    String token = Updater.request(app, "savelog");
                    problem = Updater.waitForResult(app, token, 30000);
                } catch (IOException e) {
                    problem = e.getMessage();
                }
                final String why = problem;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        working = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (why == null) showDone("Saved to Download/voice-search-log.txt",
                                "Emails, tokens and addresses are removed. Read it, then attach it to the issue.");
                        else showDone("Couldn't save the log", why);
                    }
                });
            }
        }, "save-log").start();
    }

    // ----- uploading -----

    /** Collects the log and uploads it on a background thread, then shows the code (or the fallback). */
    private void startUpload() {
        if (working) return;
        working = true;
        showMessage("Getting your log ready\u2026", null);
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String[] titleBody = collect(app);
                final LogUpload.Result r = LogUpload.upload(titleBody[2], "Voice Search log");
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        working = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (r.id != null) showUploaded(r.id);
                        else showFallback(r.why, titleBody[0], titleBody[1]);
                    }
                });
            }
        }, "upload-log").start();
    }

    /** The title, the body for a new-issue link, and the text to upload. Slow (runs logcat), so not on the main thread. */
    private static String[] collect(Context c) {
        String appVersion = "unknown";
        try {
            appVersion = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // leaves "unknown"
        }
        Targets.Target def = ChooserActivity.current(c);
        String os = getprop("ro.build.version.name");
        List<String> installed = new ArrayList<>();
        List<Targets.Target> all = new ArrayList<>();
        java.util.Collections.addAll(all, Targets.ALL);
        java.util.Collections.addAll(all, Targets.NO_SEARCH);
        for (Targets.Target t : all) {
            if (t.mode != Targets.Mode.AMAZON_SEARCH && ChooserActivity.isInstalled(c, t.packageName)) installed.add(t.name);
        }
        String facts = ReportBuilder.facts(
                "Voice Search", appVersion,
                "Stick model", Build.MODEL,
                "Fire OS", os.isEmpty() ? Build.DISPLAY : os,
                "Android", Build.VERSION.RELEASE,
                "Language", Locale.getDefault().toLanguageTag(),
                "Default app", def == null ? "none" : def.name,
                "Supported apps installed", installed.isEmpty() ? "none" : join(installed),
                "Voice typing in keyboards", ChooserActivity.kbVoiceOn(c) ? "On" : "Off",
                "debug.alm.enable", getprop("debug.alm.enable"));
        String[] secrets = {
            getprop("ro.serialno"), getprop("ro.boot.serialno"),
            Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID),
        };
        String appLog = ownLog();
        String moduleLog = readText(new File(Updater.dir(c), "module.log"), 200000);
        String body = ReportBuilder.body(facts, "", appLog, moduleLog, secrets, BODY_MAX);
        String title = ReportBuilder.title(appVersion, Build.MODEL, os, def == null ? "none" : def.name);
        // Beta builds also keep the keyboard voice-typing log beside module.log; release builds have none.
        String kbOld = Beta.ON ? readText(new File(Updater.dir(c), "kb.log.1"), KB_LOG_MAX) : "";
        String kbNew = Beta.ON ? readText(new File(Updater.dir(c), "kb.log"), KB_LOG_MAX) : "";
        String upload = ReportBuilder.uploadBody(facts, appLog, moduleLog, kbOld, kbNew, secrets, LogUpload.UPLOAD_MAX);
        return new String[] {title, body, upload};
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) sb.append(sb.length() == 0 ? "" : ", ").append(s);
        return sb.toString();
    }

    /** The app's own recent log lines (an app can only read its own). */
    private static String ownLog() {
        try {
            Process p = new ProcessBuilder("logcat", "-d", "-v", "time", "-t", String.valueOf(LOG_LINES))
                    .redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
            p.destroy();
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return "(couldn't read the log: " + e.getClass().getSimpleName() + ")\n";
        }
    }

    /** The newest (last) maxBytes of a log file the add-on script writes into the shared folder; "" if it isn't there. */
    private static String readText(File f, int maxBytes) {
        if (!f.isFile()) return "";
        try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(f, "r")) {
            long len = in.length();
            // one extra byte, so a tail that begins exactly at a line start is recognised
            long from = Math.max(0, len - maxBytes - 1);
            byte[] data = new byte[(int) (len - from)];
            in.seek(from);
            in.readFully(data);
            return ReportBuilder.tailText(data, maxBytes);
        } catch (IOException e) {
            return "";
        }
    }

    private static String getprop(String name) {
        try {
            Process p = new ProcessBuilder("getprop", name).redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line = r.readLine();
                p.destroy();
                return line == null ? "" : line.trim();
            }
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    // ----- small helpers (the look matches ChooserActivity) -----

    private View button(String label, View.OnClickListener onClick) {
        TextView b = text(label, 22, Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(48), dp(14), dp(48), dp(14));
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(ChooserActivity.CARD);
        bg.setCornerRadius(dp(16));
        b.setBackground(bg);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        b.setFocusable(true);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                bg.setStroke(hasFocus ? dp(4) : 0, Color.WHITE);
                bg.setColor(hasFocus ? ChooserActivity.ACCENT : ChooserActivity.CARD);
                ((TextView) v).setTextColor(hasFocus ? ChooserActivity.BACKGROUND : Color.WHITE);
            }
        });
        b.setOnClickListener(onClick);
        return b;
    }

    private TextView text(String s, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        return v;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
