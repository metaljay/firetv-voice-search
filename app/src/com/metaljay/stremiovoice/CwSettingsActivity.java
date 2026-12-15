package com.metaljay.stremiovoice;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.content.pm.PackageManager;

import java.util.List;

/**
 * The Continue Watching page, opened from the Continue Watching row of the settings screen: the
 * On/Off switch, how many cards go on the home screen (1 to 6), how long a title may go unwatched
 * before it is hidden (3, 7, 14 or 30 days), a switch for each covered app that is installed, and a
 * line saying what the row is doing (when it was last updated, or that Amazon's row is missing).
 * Every press saves at once and asks the add-on to redraw the row, which it does within about a
 * minute. The values and their order are decided in {@link SettingsModel}; saving is in
 * {@link ContinueWatching}. Same look and focus outline as {@link ChooserActivity}.
 */
public class CwSettingsActivity extends Activity {

    private static final int PANEL = 0xFF22304A; // a focused row
    private static final int ORANGE = 0xFFFFB84D;
    /** How often the status line is read again while the page is open. */
    private static final long STATUS_REFRESH_MS = 5000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView masterValue;
    private TextView maxValue;
    private TextView daysValue;
    private TextView status;
    private LinearLayout appBox;
    /** The tag of the view that had focus when the page was left, to put it back. */
    private String focusKey;

    private final Runnable refreshStatus = new Runnable() {
        @Override
        public void run() {
            showStatus();
            ui.postDelayed(this, STATUS_REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(ChooserActivity.BACKGROUND);
        root.setPadding(dp(48), dp(28), dp(48), dp(22));

        // One centred column, as on the settings screen.
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int wide = getResources().getDisplayMetrics().widthPixels - dp(96);
        root.addView(col, new LinearLayout.LayoutParams(Math.min(dp(3 * (216 + 12)), wide),
                LinearLayout.LayoutParams.MATCH_PARENT));

        TextView title = text("Continue Watching", 30, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(6), 0, 0, dp(6));
        col.addView(title);

        masterValue = valueRow(col, "Continue Watching", "master", new Runnable() {
            @Override
            public void run() {
                ContinueWatching.setMaster(CwSettingsActivity.this, !ContinueWatching.masterOn(CwSettingsActivity.this));
                showValues();
            }
        });
        maxValue = valueRow(col, "Cards on the home screen", "max", new Runnable() {
            @Override
            public void run() {
                int next = SettingsModel.cwMaxNext(ContinueWatching.maxCards(CwSettingsActivity.this));
                ContinueWatching.setMaxCards(CwSettingsActivity.this, next);
                showValues();
            }
        });
        daysValue = valueRow(col, "Hide titles not watched for", "days", new Runnable() {
            @Override
            public void run() {
                int next = SettingsModel.cwDaysNext(ContinueWatching.days(CwSettingsActivity.this));
                ContinueWatching.setDays(CwSettingsActivity.this, next);
                showValues();
            }
        });

        TextView appsLabel = text("Apps", 18, ChooserActivity.GREY);
        appsLabel.setPadding(dp(6), dp(10), 0, dp(2));
        col.addView(appsLabel);
        appBox = new LinearLayout(this);
        appBox.setOrientation(LinearLayout.HORIZONTAL);
        appBox.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(appBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        status = text("", 17, ChooserActivity.ACCENT);
        status.setPadding(dp(6), dp(12), dp(6), 0);
        col.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ChooserActivity.BACKGROUND);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(refreshStatus);
        View f = getCurrentFocus();
        focusKey = f == null || f.getTag() == null ? null : String.valueOf(f.getTag());
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildApps();
        showValues();
        ui.removeCallbacks(refreshStatus);
        ui.postDelayed(refreshStatus, STATUS_REFRESH_MS);

        View want = focusKey == null ? null : getWindow().getDecorView().findViewWithTag(focusKey);
        if (want == null) want = getWindow().getDecorView().findViewWithTag("master");
        if (want != null) want.requestFocus();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ----- what the page shows -----

    private void showValues() {
        masterValue.setText(ContinueWatching.masterOn(this) ? "On" : "Off");
        maxValue.setText(String.valueOf(ContinueWatching.maxCards(this)));
        daysValue.setText(ContinueWatching.days(this) + " days");
        showStatus();
    }

    private void showStatus() {
        String line = ContinueWatching.pageStatus(this);
        if (!ContinueWatching.masterOn(this)) line = "Off: no cards are shown.";
        boolean problem = line != null && (line.startsWith("Waiting") || line.startsWith("Paused") || line.contains("didn't work"));
        status.setText(line == null ? "" : line);
        status.setTextColor(problem ? ORANGE : ChooserActivity.ACCENT);
        status.setVisibility(line == null ? View.GONE : View.VISIBLE);
    }

    /** One switch tile for each covered app that is installed (and enabled); none for the others. */
    private void buildApps() {
        appBox.removeAllViews();
        List<Targets.Target> apps = SettingsModel.cwApps(ContinueWatching.COVERED, ChooserActivity.installedTargets(this));
        for (final Targets.Target t : apps) {
            final LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(4), dp(8), dp(4), dp(8));
            tile.setTag("app_" + t.id);
            final GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(ChooserActivity.CARD);
            tile.setBackground(bg);

            ImageView icon = new ImageView(this);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            try {
                Drawable d = getPackageManager().getApplicationIcon(t.packageName);
                icon.setImageDrawable(d);
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                // a tile without a picture still works
            }
            tile.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
            TextView name = text(t.name, 15, Color.WHITE);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            name.setPadding(0, dp(4), 0, 0);
            tile.addView(name);
            final TextView value = text("", 18, ChooserActivity.ACCENT);
            value.setTypeface(Typeface.DEFAULT_BOLD);
            value.setGravity(Gravity.CENTER);
            tile.addView(value);
            value.setText(ContinueWatching.appOn(this, t.id) ? "On" : "Off");

            tile.setFocusable(true);
            tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    bg.setStroke(hasFocus ? dp(5) : 0, Color.WHITE);
                    bg.setColor(hasFocus ? PANEL : ChooserActivity.CARD);
                }
            });
            tile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean on = !ContinueWatching.appOn(CwSettingsActivity.this, t.id);
                    ContinueWatching.setAppOn(CwSettingsActivity.this, t.id, on);
                    value.setText(on ? "On" : "Off");
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            appBox.addView(tile, lp);
        }
        if (apps.isEmpty()) {
            TextView none = text("None of the covered apps is installed.", 17, ChooserActivity.GREY);
            none.setPadding(dp(6), dp(4), 0, dp(4));
            appBox.addView(none);
        }
    }

    // ----- the look: the same wide row and focus outline as the settings screen -----

    /** A wide row with a name at the left and a value at the right; a press runs onPress. Returns the value's view. */
    private TextView valueRow(LinearLayout col, String label, String tag, final Runnable onPress) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(24), dp(10), dp(24), dp(10));
        row.setTag(tag);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(ChooserActivity.CARD);
        row.setBackground(bg);

        TextView name = text(label, 22, Color.WHITE);
        name.setSingleLine(true);
        row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView value = text("", 24, ChooserActivity.ACCENT);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(value);

        row.setFocusable(true);
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                bg.setStroke(hasFocus ? dp(5) : 0, Color.WHITE);
                bg.setColor(hasFocus ? PANEL : ChooserActivity.CARD);
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onPress.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.leftMargin = dp(6);
        lp.rightMargin = dp(6);
        col.addView(row, lp);
        return value;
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
