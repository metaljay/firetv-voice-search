package com.metaljay.stremiovoice;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;

/**
 * The link on every Continue Watching card the home screen shows. The card carries only an opaque
 * id (S.card); what it opens, and where, is looked up here at press time, so it stays right if the
 * card on screen is a version behind, and no stream address or login ever goes into Amazon's cache.
 *
 * Pressed: opens the title in its app and closes. With S.act=remove (the menu's "Remove from
 * Continue Watching"): saves the removal, covers the home screen for a moment (its row is only
 * redrawn while it is in the background), waits for the add-on to update the row, and closes.
 *
 * Exported because the home screen starts it. Any app could start it with a card id, which can
 * only open or remove one of our own cards.
 */
public class CardActivity extends Activity {

    private static final String TAG = "VoiceSearch";
    private static final long REMOVE_WAIT_MS = 8000;

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        String card = in == null ? null : in.getStringExtra("card");
        String act = in == null ? null : in.getStringExtra("act");
        if (card == null || !card.matches("[0-9a-f]{12}")) {
            finish();
            return;
        }
        if ("remove".equals(act)) {
            remove(card);
        } else {
            open(card);
            finish();
        }
    }

    private void open(String card) {
        Map<String, Object> entry = ContinueWatching.lookup(this, card);
        String link = CardTarget.link(entry);
        if (link == null && CardTarget.openOnly(entry)) {
            openApp(entry);
            return;
        }
        if (link == null) {
            // An old card the index no longer knows (it is being replaced), or an app we can't open directly.
            Toast.makeText(this, "Continue Watching is updating. Try again in a moment.", Toast.LENGTH_LONG).show();
            ContinueWatching.requestUpdate(this, "switch");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String pkg = CardTarget.packageFor(entry);
            if (pkg != null) i.setPackage(pkg);
            if (CardTarget.freshStart(entry)) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            Log.i(TAG, "card opened");
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "card could not be opened");
            Toast.makeText(this, "Couldn't open that.", Toast.LENGTH_LONG).show();
        }
    }

    /** An app with no link to a title (TiviMate): just open it, on its own start screen. */
    private void openApp(Map<String, Object> entry) {
        String pkg = CardTarget.packageFor(entry);
        Intent i = pkg == null ? null : getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null && pkg != null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Toast.makeText(this, "Couldn't open that.", Toast.LENGTH_LONG).show();
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            Log.i(TAG, "card opened");
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "card could not be opened");
            Toast.makeText(this, "Couldn't open that.", Toast.LENGTH_LONG).show();
        }
    }

    private void remove(String card) {
        TextView t = new TextView(this);
        t.setText("Removing…");
        t.setTextColor(Color.WHITE);
        t.setTextSize(28);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(Color.BLACK);
        setContentView(t);
        final long before = CwStatus.time(ContinueWatching.statusText(this));
        ContinueWatching.remove(this, card);
        final long start = System.currentTimeMillis();
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                long now = CwStatus.time(ContinueWatching.statusText(CardActivity.this));
                if (now > before || System.currentTimeMillis() - start > REMOVE_WAIT_MS) {
                    finish();
                } else {
                    main.postDelayed(this, 300);
                }
            }
        }, 600);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
