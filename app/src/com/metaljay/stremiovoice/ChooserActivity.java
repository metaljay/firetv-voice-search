package com.metaljay.stremiovoice;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Voice Search settings screen, all on one screen: a tile for each app (the voice button
 * searches in the picked one), one Continue Watching On/Off button and four small links (Updates,
 * Help, Support, Remove), plus an "Update ready" button when an update is waiting. Opened from the
 * small "Voice Search" tile app (Amazon's home screen hides system apps such as this one) or by
 * saying "Voice Search settings". A pick is saved at once and read on every search, so nothing
 * needs restarting. Also holds the small helpers the service uses to read that choice.
 * Which tiles show and which is picked is decided in {@link SettingsModel}.
 */
public class ChooserActivity extends Activity {

    private static final String PREFS = "voice_search";
    private static final String KEY_TARGET = "target";
    // The app the voice button would really search in right now (the saved choice, or the fallback
    // when nothing is saved or the saved app is gone). The add-on's script reads this, not
    // "target", to switch the TiviMate helper on and off. "none" when no supported app is installed.
    private static final String KEY_ACTIVE_TARGET = "active_target";
    // TiviMate only: get it ready while the user talks. "idle" (default) or "always", see TiviMatePrewarm.
    // Not on the screen any more (2.8); a saved "always" is kept and still honoured.
    static final String KEY_TIVIMATE_PREWARM = "tivimate_prewarm";

    static final int BACKGROUND = 0xFF0B0F1A;
    static final int CARD = 0xFF161D2E;
    static final int ACCENT = 0xFF00CAFF;
    static final int GREY = 0xFFA9B4C8;

    // The screen
    private LinearLayout tileBox;
    private View updateReady;
    private TextView note;
    private TextView cwValue;
    private TextView cwDetail;
    private TextView kbValue;
    private final java.util.Map<String, TileView> tileViews = new java.util.LinkedHashMap<>();
    /** Which view had the focus when the screen was left (a tile's app id, "cw" or a link), to put it back. */
    private String focusKey;

    // ----- helpers shared with the service -----

    static String savedTargetId(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_TARGET, null);
    }

    static void saveTargetId(Context context, String id) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_TARGET, id).commit();
        publishActiveTarget(context);
    }

    /** "Voice typing in keyboards": the saved choice, or the default (On in a beta, Off in a release). */
    static boolean kbVoiceOn(Context context) {
        return SettingsModel.kbVoiceOn(context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(SettingsModel.KB_VOICE_KEY, null), Beta.ON);
    }

    static void setKbVoice(Context context, boolean on) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(SettingsModel.KB_VOICE_KEY, SettingsModel.kbVoiceValue(on)).commit();
    }

    static String tivimatePrewarm(Context context) {
        return TiviMatePrewarm.normalise(
                context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_TIVIMATE_PREWARM, null));
    }

    /** Writes the app the next search would use, for the add-on's script. Call when it may have changed. */
    static void publishActiveTarget(Context context) {
        publishActiveTarget(context, null);
    }

    /**
     * Same, but with an app that was just reached by name: the script then sees that app (so the
     * TiviMate helper is on while a by-name TiviMate search is under way), until the next call
     * without one puts the default back.
     */
    static void publishActiveTarget(Context context, Targets.Target byName) {
        Targets.Target t = byName != null ? byName : current(context);
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_ACTIVE_TARGET, t == null ? "none" : t.id).commit();
    }

    /**
     * True when the app is installed and switched on. A disabled app counts as missing everywhere:
     * no tile, never the default, and a spoken "... on <app>" falls back as for an app that isn't there.
     */
    static boolean isInstalled(Context context, String packageName) {
        try {
            java.util.Map<String, Boolean> one = new java.util.HashMap<>();
            one.put(packageName, context.getPackageManager().getApplicationInfo(packageName, 0).enabled);
            return !SettingsModel.usablePackages(one).isEmpty();
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static Set<String> installedTargets(Context context) {
        Set<String> out = new HashSet<>();
        for (Targets.Target t : Targets.ALL) {
            if (isInstalled(context, t.packageName)) out.add(t.packageName);
        }
        return out;
    }

    /** The app the next search will use, or null if no supported app is installed. */
    static Targets.Target current(Context context) {
        return Targets.choose(savedTargetId(context), installedTargets(context));
    }

    // ----- the screen -----

    private static final int PANEL = 0xFF22304A; // a focused tile
    private static final int PICKED = 0xFF16304A; // the picked tile
    private static final int ORANGE = 0xFFFFB84D;

    /** One app tile: its icon and name, painted as picked and/or focused. */
    private final class TileView {
        final Targets.Target target;
        final LinearLayout view;
        final GradientDrawable bg = new GradientDrawable();
        final TextView name;
        boolean picked;
        boolean focused;

        TileView(Targets.Target t, boolean picked) {
            target = t;
            this.picked = picked;
            view = new LinearLayout(ChooserActivity.this);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setGravity(Gravity.CENTER);
            view.setPadding(dp(8), dp(8), dp(8), dp(8));
            view.setBackground(bg);
            bg.setCornerRadius(dp(18));
            view.setFocusable(true);
            view.setTag(t.id);

            ImageView icon = new ImageView(ChooserActivity.this);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Drawable d = iconOf(t);
            if (d != null) icon.setImageDrawable(d);
            view.addView(icon, new LinearLayout.LayoutParams(dp(TILE_ICON), dp(TILE_ICON)));

            name = text(label(t), 19, Color.WHITE);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            name.setPadding(0, dp(4), 0, 0);
            view.addView(name);
            paint();
        }

        void paint() {
            bg.setColor(focused ? PANEL : picked ? PICKED : CARD);
            // Focus is the thick white edge; the picked tile keeps a blue edge and a tick when not focused.
            bg.setStroke(focused ? dp(5) : picked ? dp(3) : 0, focused ? Color.WHITE : ACCENT);
            name.setText((picked ? "✓ " : "") + label(target));
            name.setTextColor(picked ? ACCENT : Color.WHITE);
            name.setTypeface(picked ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // The stick draws at 2x (960 x 540 dp on a 1080p TV), so the whole screen has to fit in 540 dp.
    private static final int TILE_ICON = 58;
    private static final int TILE_W = 216;
    private static final int TILE_H = 114;

    /** The tile's name: Amazon's own search is just "Amazon". */
    private static String label(Targets.Target t) {
        return t == Targets.AMAZON ? "Amazon" : t.name;
    }

    /** A plain magnifying glass, drawn here (no picture file): Amazon's own launcher icon looks like a profile picture. */
    private static final class SearchIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SearchIcon() {
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width();
            float u = w / 100f;
            paint.setStrokeWidth(10 * u);
            float cx = getBounds().left + 42 * u, cy = getBounds().top + 42 * u;
            c.drawCircle(cx, cy, 26 * u, paint);
            c.drawLine(cx + 19 * u, cy + 19 * u, getBounds().left + 86 * u, getBounds().top + 86 * u, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private Drawable iconOf(Targets.Target t) {
        if (t == Targets.AMAZON) return new SearchIcon();
        try {
            return getPackageManager().getApplicationIcon(t.packageName);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Hidden test setting for Continue Watching's two update modes: "a" = when the stick goes to sleep
        // only, "b" (default) = also a check each minute. Set with: am start -n .../.ChooserActivity --es cw_mode a
        String mode = getIntent() == null ? null : getIntent().getStringExtra("cw_mode");
        if ("a".equals(mode) || "b".equals(mode)) ContinueWatching.setMode(this, mode);
        ContinueWatching.migrate(this); // 2.8: clears the old per-app "off" switches, once

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(BACKGROUND);
        // Everything fits on one 1080p screen. The padding keeps it inside a TV's overscan edge.
        root.setPadding(dp(48), dp(28), dp(48), dp(22));

        // One centred column, so the title, the tiles, the button and the links line up.
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int wide = getResources().getDisplayMetrics().widthPixels - dp(96);
        root.addView(col, new LinearLayout.LayoutParams(Math.min(dp(3 * (TILE_W + 12)), wide),
                LinearLayout.LayoutParams.MATCH_PARENT));

        // Header: the title, and "Update ready" at the right when there is one.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)));
        TextView title = text("Voice Search", 30, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(6), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        updateReady = actionButton("Update ready", "update", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(ChooserActivity.this, UpdatesActivity.class));
            }
        });
        updateReady.setVisibility(View.GONE);
        header.addView(updateReady);

        tileBox = new LinearLayout(this);
        tileBox.setOrientation(LinearLayout.VERTICAL);
        tileBox.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(2);
        col.addView(tileBox, tlp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(8);
        clp.leftMargin = dp(6);
        clp.rightMargin = dp(6);
        col.addView(continueWatchingButton(), clp);

        // The second wide row: keyboards' own voice typing.
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        klp.topMargin = dp(8);
        klp.leftMargin = dp(6);
        klp.rightMargin = dp(6);
        col.addView(kbVoiceButton(), klp);

        // The four links.
        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(10);
        col.addView(links, llp);
        links.addView(link("Updates", "updates", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(ChooserActivity.this, UpdatesActivity.class));
            }
        }));
        links.addView(link("Help", "help", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(ChooserActivity.this, ReportActivity.class));
            }
        }));
        links.addView(link("☕ Support", "support", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(ChooserActivity.this, SupportActivity.class));
            }
        }));
        links.addView(link("Remove", "remove", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmRemove();
            }
        }));

        // One line for news: "Removing...", a went-back notice. Empty most of the time.
        note = text("", 16, ACCENT);
        note.setGravity(Gravity.CENTER);
        note.setVisibility(View.GONE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(8);
        col.addView(note, nlp);

        // Scrolls only if a smaller screen can't fit it all; the remote's focus scrolls it.
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onPause() {
        View f = getCurrentFocus();
        focusKey = f == null || f.getTag() == null ? null : String.valueOf(f.getTag());
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildTiles();
        updateContinueWatching();
        kbValue.setText(kbVoiceOn(this) ? "On" : "Off");

        Updater.Release offer = Updater.available(this);
        updateReady.setVisibility(SettingsModel.updateButtonShows(offer != null,
                offer != null && Updater.isSkipped(this, offer.version),
                Updater.stagedVersion(this) != null) ? View.VISIBLE : View.GONE);

        String notice = Updater.takeNotice(this);
        if (notice != null) say(notice, ORANGE);

        View want = focusKey == null ? null : getWindow().getDecorView().findViewWithTag(focusKey);
        if (want == null || want.getVisibility() != View.VISIBLE) {
            TileView picked = null;
            for (TileView t : tileViews.values()) if (t.picked) picked = t;
            want = picked != null ? picked.view : tileViews.isEmpty() ? null : tileViews.values().iterator().next().view;
        }
        if (want != null) want.requestFocus();
    }

    private void say(String text, int color) {
        note.setText(text);
        note.setTextColor(color);
        note.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ----- the tiles -----

    /** Draws the tiles: installed apps plus Amazon, as many to a line as {@link SettingsModel} says. */
    private void buildTiles() {
        tileBox.removeAllViews();
        tileViews.clear();
        List<SettingsModel.Tile> tiles = SettingsModel.tiles(savedTargetId(this), installedTargets(this));
        int[] sizes = SettingsModel.rowSizes(tiles.size());
        int next = 0;
        for (int size : sizes) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER);
            for (int i = 0; i < size; i++, next++) {
                final SettingsModel.Tile t = tiles.get(next);
                final TileView tv = new TileView(t.target, t.selected);
                tileViews.put(t.target.id, tv);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(TILE_W), dp(TILE_H));
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                line.addView(tv.view, lp);
                tv.view.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean hasFocus) {
                        tv.focused = hasFocus;
                        tv.paint();
                    }
                });
                tv.view.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pick(t.target);
                    }
                });
            }
            tileBox.addView(line);
        }
    }

    /** A pick saves at once and moves the highlight; nothing else changes on the screen. */
    private void pick(Targets.Target t) {
        saveTargetId(this, t.id);
        Targets.Target now = current(this);
        for (TileView tv : tileViews.values()) {
            tv.picked = tv.target == now;
            tv.paint();
        }
    }

    // ----- Continue Watching -----

    /** The one On/Off button. A press flips it and saves at once; the add-on redraws the home screen's row. */
    private View continueWatchingButton() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(24), dp(10), dp(24), dp(10));
        row.setTag("cw");
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(CARD);
        row.setBackground(bg);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text("Continue Watching", 22, Color.WHITE));
        cwDetail = text("", 15, ORANGE); // only when something is wrong (paused, trying again)
        cwDetail.setSingleLine(true);
        cwDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cwDetail.setVisibility(View.GONE);
        words.addView(cwDetail);
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        cwValue = text("On", 24, ACCENT);
        cwValue.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(cwValue);

        row.setFocusable(true);
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                bg.setStroke(hasFocus ? dp(5) : 0, Color.WHITE);
                bg.setColor(hasFocus ? PANEL : CARD);
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ContinueWatching.setMaster(ChooserActivity.this, !ContinueWatching.masterOn(ChooserActivity.this));
                updateContinueWatching();
            }
        });
        return row;
    }

    /**
     * The second wide row, "Voice typing in keyboards" On/Off, in the same style as the Continue Watching one.
     * While a keyboard is showing the voice button goes to Fire TV, so the keyboard's own voice typing works.
     */
    private View kbVoiceButton() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(24), dp(10), dp(24), dp(10));
        row.setTag("kb");
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(CARD);
        row.setBackground(bg);

        TextView title = text("Voice typing in keyboards", 22, Color.WHITE);
        title.setSingleLine(true);
        row.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        kbValue = text(kbVoiceOn(this) ? "On" : "Off", 24, ACCENT);
        kbValue.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(kbValue);

        row.setFocusable(true);
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                bg.setStroke(hasFocus ? dp(5) : 0, Color.WHITE);
                bg.setColor(hasFocus ? PANEL : CARD);
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = !kbVoiceOn(ChooserActivity.this);
                setKbVoice(ChooserActivity.this, on);
                kbValue.setText(on ? "On" : "Off");
            }
        });
        return row;
    }

    private void updateContinueWatching() {
        boolean on = ContinueWatching.masterOn(this);
        cwValue.setText(on ? "On" : "Off");
        String line = ContinueWatching.statusLine(this); // "On", "Off", or a sentence when something is wrong
        boolean plain = "On".equals(line) || "Off".equals(line);
        cwDetail.setText(line);
        cwDetail.setVisibility(plain ? View.GONE : View.VISIBLE);
    }

    // ----- the links -----

    private View link(String label, String key, View.OnClickListener onClick) {
        View b = actionButton(label, key, onClick);
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMargins(dp(8), 0, dp(8), 0);
        return b;
    }

    /** "Remove": asks first, then has the add-on take itself away at the next restart. */
    private void confirmRemove() {
        AlertDialog d = new AlertDialog.Builder(ChooserActivity.this)
                .setTitle("Remove Voice Search?")
                .setMessage("Alexa gets the button back after a restart.")
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        remove();
                    }
                })
                .setNegativeButton("Cancel", null)
                .create();
        d.show();
        d.getButton(DialogInterface.BUTTON_NEGATIVE).requestFocus(); // the safe choice
    }

    /** Sends the "remove" request (the add-on does it as root); no root is needed here. */
    private void remove() {
        say("Removing…", ACCENT);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String problem;
                try {
                    String token = Updater.request(ChooserActivity.this, "remove");
                    problem = Updater.waitForResult(ChooserActivity.this, token, 30000);
                } catch (IOException e) {
                    problem = e.getMessage();
                }
                final String why = problem;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (why != null) {
                            say("Couldn't remove it: " + why, ORANGE);
                            return;
                        }
                        say("Voice Search will be removed at the next restart.", ACCENT);
                        new AlertDialog.Builder(ChooserActivity.this)
                                .setTitle("Voice Search will be removed")
                                .setMessage("Restart the stick to finish. After that you can uninstall the Voice Search "
                                        + "app from Fire TV Settings, Applications.")
                                .setPositiveButton("Restart now", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int which) {
                                        restart();
                                    }
                                })
                                .setNegativeButton("Later", null)
                                .show();
                    }
                });
            }
        }, "remove-request").start();
    }

    /** Asks the add-on to restart the stick (the same request the Updates screen uses). */
    private void restart() {
        say("Restarting…", ACCENT);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String problem;
                try {
                    String token = Updater.request(ChooserActivity.this, "restart");
                    problem = Updater.waitForResult(ChooserActivity.this, token, 30000);
                } catch (IOException e) {
                    problem = e.getMessage();
                }
                if (problem == null) return; // answered "ok": the stick is restarting
                final String why = problem;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        say("Couldn't restart: " + why, ORANGE);
                    }
                });
            }
        }, "remove-restart").start();
    }

    private View actionButton(String label, String key, View.OnClickListener onClick) {
        TextView b = text(label, 18, Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true); // a label never breaks onto a second line
        b.setPadding(dp(22), dp(7), dp(22), dp(7));
        b.setTag(key);
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(16));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        b.setLayoutParams(lp);
        b.setFocusable(true);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                bg.setStroke(hasFocus ? dp(4) : 0, Color.WHITE);
                bg.setColor(hasFocus ? ACCENT : CARD);
                ((TextView) v).setTextColor(hasFocus ? BACKGROUND : Color.WHITE);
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
