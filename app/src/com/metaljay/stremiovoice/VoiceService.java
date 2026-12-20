package com.metaljay.stremiovoice;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import android.view.KeyEvent;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground service. The system sends a broadcast when the remote's voice
 * button goes down and up (the diversion switch must be on). On button-down
 * we start Alexa's speech-to-text service, on button-up we stop it, and when
 * the words come back we open the chosen app's search for them.
 *
 * Everything here runs on the main thread, as the speech recogniser requires.
 */
public class VoiceService extends Service {

    static final String TAG = "VoiceSearch";

    /**
     * Test entry: root sends this (extra "words") to run the same path as spoken words, without
     * the remote. The service is not exported, so only root and the system can send it:
     * su -c am start-foreground-service -n com.metaljay.stremiovoice/.VoiceService
     *      -a com.metaljay.stremiovoice.SEARCH --es words "sky news"
     */
    static final String ACTION_SEARCH = "com.metaljay.stremiovoice.SEARCH";
    static final String EXTRA_WORDS = "words";

    private static final String ACTION_KEY_INFO = "com.amazon.tv.alm.action.KEY_INFO";
    private static final String EXTRA_KEY_EVENT = "KeyEvent";
    private static final ComponentName SPEECH_SERVICE = new ComponentName(
            "com.amazon.vizzini", "com.amazon.vizzini.voiceservice.SpeechToTextService");
    // Keeps its original id on purpose: renaming it would leave a stale channel on sticks that update.
    private static final String CHANNEL_ID = "stremio_voice";
    private static final int NOTIFICATION_ID = 1;

    /** How long to wait for words after the button is released. */
    private static final long RESULT_TIMEOUT_MS = 5000;
    /** Safety net in case the button-up broadcast never arrives. */
    private static final long MAX_HOLD_MS = 20000;
    /** How long the bar stays up after the chosen app has been asked to open. */
    private static final long BAR_LINGER_MS = 3000;
    /** Amazon's own search results screen (in the home-screen app) and how it is asked for. */
    private static final ComponentName AMAZON_RESULTS = new ComponentName(
            "com.amazon.tv.launcher", "com.amazon.tv.launcher.deeplink.activity.SearchResultsDeepLinkActivityDI");
    /** TiviMate's main screen: its only screen another app may open. */
    private static final String TIVIMATE_MAIN = "ar.tvplayer.tv.ui.MainActivity";
    /** How long the next press belongs to Alexa after "Alexa" was said (the script's window is the same). */
    private static final long ALEXA_WINDOW_MS = 15000;
    /** The titles this household has searched for (see TitleFixer), kept in the app's own files. */
    private static final String KNOWN_FILE = "known_titles";

    /** How long the TiviMate helper stays on after TiviMate was reached by name (it is not the default). */
    private static final long BY_NAME_HELPER_MS = 60000;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Separate from main, whose callbacks are cleared on every press: puts the default back for the script. */
    private final Handler later = new Handler(Looper.getMainLooper());
    private final Runnable republishDefault = new Runnable() {
        @Override
        public void run() {
            ChooserActivity.publishActiveTarget(VoiceService.this);
        }
    };
    /** Test hook only: pretend this app is the default (see onStartCommand). */
    private Targets.Target testTarget = null;
    private ListeningBar bar;
    private SpeechRecognizer recognizer;

    /** When the voice button went down (for the TIMING log lines). */
    private static volatile long pressAtMs = 0;

    /** Logs one TIMING line: the step, in milliseconds since the button went down. */
    static void timing(String step) {
        long t = pressAtMs == 0 ? -1 : System.currentTimeMillis() - pressAtMs;
        Log.i(TAG, "TIMING " + t + " " + step);
    }

    /** Counts button presses, so late callbacks from an older press can be ignored. */
    private int session = 0;
    private boolean active = false;   // a press is being handled
    private boolean released = false; // its button-up has arrived
    private long releasedAtMs = 0;    // when, for telling a tap from a hold
    private boolean retried = false;  // this press has already listened again after an early timeout
    private KeyEvent pressEvent;      // the press's key event, kept so listening can be started again
    private boolean destroyed = false;

    /** Held while the button is held, so the programme goes quiet and the microphone hears the person. */
    private AudioFocusRequest audioFocus;
    private final Object knownLock = new Object();
    private List<TitleFixer.Known> known; // loaded on first use; newest first
    private final AtomicBoolean learning = new AtomicBoolean(false);

    /** An app was installed, removed or replaced: the app the button searches in may have changed. */
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Uri data = intent.getData();
            String pkg = data == null ? null : data.getSchemeSpecificPart();
            for (Targets.Target t : Targets.ALL) {
                if (t.packageName.equals(pkg)) {
                    ChooserActivity.publishActiveTarget(VoiceService.this);
                    Targets.Target now = ChooserActivity.current(VoiceService.this);
                    Log.i(TAG, "a supported app changed (" + pkg + "), now searching in " + (now == null ? "nothing" : now.name));
                    return;
                }
            }
        }
    };

    /**
     * The stick going to sleep (TV off, or the sleep timer): the moment Continue Watching brings the
     * home screen's row up to date, because the home screen isn't showing then. Only a request file
     * is written; the add-on's root script does the rest (and only if it is switched on).
     */
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) ContinueWatching.screenChanged(context, false);
            else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) ContinueWatching.screenChanged(context, true);
        }
    };

    private final BroadcastReceiver keyReceiver = new BroadcastReceiver() {
        @Override
        @SuppressWarnings("deprecation") // the typed overload only exists from Android 13; the stick runs 11
        public void onReceive(Context context, Intent intent) {
            KeyEvent event = intent.getParcelableExtra(EXTRA_KEY_EVENT);
            if (event == null) {
                Log.w(TAG, "KEY_INFO without a KeyEvent");
                return;
            }
            Log.i(TAG, "KEY_INFO keycode=" + event.getKeyCode() + " action=" + event.getAction()
                    + " repeat=" + event.getRepeatCount());
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) onButtonDown(event);
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                onButtonUp();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        bar = new ListeningBar(this);
        startInForeground();
        registerReceiver(keyReceiver, new IntentFilter(ACTION_KEY_INFO));
        IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screen.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, screen);
        // the script learns the screen state from this file, so write it now (it may be on or off)
        android.os.PowerManager power = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (power != null) ContinueWatching.writeScreen(this, power.isInteractive());
        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED); // an app switched off or on (pm disable-user / enable)
        packages.addDataScheme("package");
        registerReceiver(packageReceiver, packages);
        ChooserActivity.publishActiveTarget(this); // right after boot, and after any update
        ContinueWatching.migrate(this); // the first start of 2.8 clears old per-app "off" switches

        Updater.dir(this); // makes the folder the add-on's script shares with the app
        UpdateJob.schedule(this); // the scheduled update check; does nothing if already scheduled
        Log.i(TAG, "service started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_SEARCH.equals(intent.getAction())) {
            String words = intent.getStringExtra(EXTRA_WORDS);
            Log.i(TAG, "test search: \"" + words + "\"");
            if (words != null) {
                final ArrayList<String> heard = new ArrayList<>();
                heard.add(words);
                pressAtMs = System.currentTimeMillis(); // so TIMING lines of a test search count from here
                // Test hook (needs root to send): "--ei talk_ms N" acts out a button press that lasts N ms
                // before the words arrive, so getting TiviMate ready can be timed without the remote.
                int talkMs = intent.getIntExtra("talk_ms", 0);
                String forced = intent.getStringExtra("target"); // test: pretend this app is the default
                testTarget = forced == null ? null : Targets.byId(forced);
                if (talkMs > 0) {
                    timing("button down (test, talking " + talkMs + " ms)");
                    maybeGetTiviMateReady();
                    main.postDelayed(new Runnable() {
                        @Override public void run() { handleResult(heard); }
                    }, talkMs);
                } else {
                    handleResult(heard);
                }
            }
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "service stopped");
        destroyed = true;
        try {
            unregisterReceiver(keyReceiver);
            unregisterReceiver(packageReceiver);
            unregisterReceiver(screenReceiver);
        } catch (RuntimeException ignored) {
            // Not registered; nothing to undo.
        }
        main.removeCallbacksAndMessages(null);
        later.removeCallbacksAndMessages(null);
        destroyRecognizer();
        giveBackAudioFocus();
        bar.hide();
        super.onDestroy();
    }

    private void startInForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "Voice Search", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Voice Search")
                .setContentText("Listening for the voice button")
                .setSmallIcon(Icon.createWithResource("android", android.R.drawable.ic_btn_speak_now))
                .build();
        startForeground(NOTIFICATION_ID, n);
    }

    // ----- one press of the voice button -----

    private void onButtonDown(KeyEvent event) {
        boolean interrupted = active;
        if (active) endSession(true);
        // A recogniser that was still working for the last press is not reused: start clean.
        if (interrupted) destroyRecognizer();
        active = true;
        released = false;
        retried = false;
        pressEvent = event;
        final int mine = ++session;
        main.removeCallbacksAndMessages(null);
        pressAtMs = System.currentTimeMillis();
        timing("button down");
        Log.i(TAG, "press: keyboard " + keyboardState());
        testTarget = null; // a test hook's pretend default lasts for one test search only
        maybeGetTiviMateReady();

        bar.showListening();
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (session == mine && active && !released) {
                    Log.w(TAG, "button-up never arrived, stopping");
                    onButtonUp();
                }
            }
        }, MAX_HOLD_MS);

        takeAudioFocus();
        try {
            startRecognizer(event);
        } catch (RuntimeException e) {
            Log.e(TAG, "could not start listening", e);
            endSession(true, "Voice service not available");
        }
    }

    /** Makes the recogniser if there is none, and starts it listening for this press. */
    private void startRecognizer(KeyEvent event) {
        if (recognizer == null) {
            Listener l = new Listener();
            recognizer = SpeechRecognizer.createSpeechRecognizer(this, SPEECH_SERVICE);
            l.owner = recognizer;
            recognizer.setRecognitionListener(l);
        }
        Intent request = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(EXTRA_KEY_EVENT, event)
                .setPackage(SPEECH_SERVICE.getPackageName());
        recognizer.startListening(request);
        Log.i(TAG, "startListening called");
    }

    /**
     * Amazon's speech service only asks for "may duck", so without this the programme keeps playing
     * into the microphone. A failure to get focus is logged and otherwise ignored.
     */
    private void takeAudioFocus() {
        if (audioFocus != null) return;
        try {
            AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            AudioFocusRequest request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .build();
            int result = audio.requestAudioFocus(request);
            audioFocus = request;
            if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) Log.i(TAG, "audio focus taken");
            else Log.w(TAG, "audio focus not given (" + result + "), carrying on");
        } catch (RuntimeException e) {
            Log.w(TAG, "could not take audio focus", e);
        }
    }

    private void giveBackAudioFocus() {
        if (audioFocus == null) return;
        try {
            AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            audio.abandonAudioFocusRequest(audioFocus);
            Log.i(TAG, "audio focus given back");
        } catch (RuntimeException e) {
            Log.w(TAG, "could not give audio focus back", e);
        }
        audioFocus = null;
    }

    /** How long the button was (or has so far been) held, in ms. */
    private long heldMs() {
        return (released ? releasedAtMs : System.currentTimeMillis()) - pressAtMs;
    }

    /** What the add-on's "kb_state" file says: "shown", "hidden", or "unknown" (no file: the setting is off or not started). */
    private String keyboardState() {
        try {
            byte[] b = new byte[16];
            try (java.io.FileInputStream in = new java.io.FileInputStream(new java.io.File(Updater.dir(this), "kb_state"))) {
                int n = in.read(b);
                String s = n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8).trim() : "";
                return "shown".equals(s) || "hidden".equals(s) ? s : "unknown";
            }
        } catch (java.io.IOException | RuntimeException e) {
            return "unknown";
        }
    }

    /**
     * TiviMate is the default app: get it to its menu while the user is still talking, if the setting
     * and the screen in front allow it (see TiviMatePrewarm). Never types and never clicks; the words
     * fill the same search in later.
     */
    private void maybeGetTiviMateReady() {
        try {
            if (ChooserActivity.current(this) != Targets.TIVIMATE || !TiviMateHelper.connected()) return;
            String front = TiviMateHelper.frontPackage();
            boolean playing = Targets.TIVIMATE.packageName.equals(front) && TiviMateHelper.tivimatePlaying();
            if (!TiviMatePrewarm.shouldPrewarm(ChooserActivity.tivimatePrewarm(this), front, playing)) {
                Log.i(TAG, "TiviMate not got ready early (front: " + front + ", playing: " + playing + ")");
                return;
            }
            PendingSearch.setGettingReady(System.currentTimeMillis());
            Log.i(TAG, "getting TiviMate ready while talking (front: " + front + ")");
            if (!Targets.TIVIMATE.packageName.equals(front)) {
                startActivity(new Intent().setComponent(new ComponentName(Targets.TIVIMATE.packageName, TIVIMATE_MAIN))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                timing("TiviMate opened (early)");
            }
            TiviMateHelper.kick();
        } catch (RuntimeException e) {
            Log.w(TAG, "could not get TiviMate ready early", e);
        }
    }

    private void onButtonUp() {
        if (!active || released) return;
        released = true;
        releasedAtMs = System.currentTimeMillis();
        final int mine = session;
        bar.showSearching();
        try {
            recognizer.stopListening();
            Log.i(TAG, "stopListening called");
        } catch (RuntimeException e) {
            Log.e(TAG, "could not stop listening", e);
            endSession(true);
            return;
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (session == mine && active) {
                    Log.w(TAG, "no result within " + RESULT_TIMEOUT_MS + " ms, giving up");
                    endSession(true, "No answer from the voice service");
                    destroyRecognizer(); // an errored connection may be dead; the next press starts clean
                }
            }
        }, RESULT_TIMEOUT_MS);
    }

    /** Stop handling the current press. If cancel is true, also abandon the recogniser's work. */
    private void endSession(boolean cancel) {
        endSession(cancel, null);
    }

    /**
     * Stop handling the current press. With a message, the bar shows it for a moment before
     * hiding, so a press that went nowhere is not silent; without one, the bar hides at once.
     */
    private void endSession(boolean cancel, String message) {
        PendingSearch.dropGettingReady(); // TiviMate stays where it got to
        active = false;
        released = false;
        main.removeCallbacksAndMessages(null);
        giveBackAudioFocus();
        if (cancel && recognizer != null) {
            try {
                recognizer.cancel();
            } catch (RuntimeException e) {
                Log.w(TAG, "cancel failed", e);
            }
        }
        if (message == null) {
            bar.hide();
            return;
        }
        bar.showMessage(message);
        final int mine = session;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (session == mine && !active) bar.hide();
            }
        }, BAR_LINGER_MS);
    }

    /** What the bar says when the speech service reports an error. */
    private String errorMessage(int code) {
        switch (code) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return QueryCleaner.notCaughtMessage(heldMs());
            default:
                return "Voice service error: " + errorName(code);
        }
    }

    private void destroyRecognizer() {
        if (recognizer != null) {
            try {
                recognizer.destroy();
            } catch (RuntimeException e) {
                Log.w(TAG, "destroy failed", e);
            }
            recognizer = null;
        }
    }

    private void handleResult(ArrayList<String> candidates) {
        giveBackAudioFocus(); // the words are in: the programme can come back up
        if (candidates == null || candidates.isEmpty()) {
            Log.i(TAG, "result was empty");
            endSession(false, QueryCleaner.notCaughtMessage(heldMs()));
            return;
        }
        String heard = candidates.get(0);
        Log.i(TAG, "guesses: " + candidates.size());
        Log.i(TAG, "heard: \"" + heard + "\"");
        timing("words heard");
        if (QueryCleaner.isAlexaRequest(heard)) {
            handOverToAlexa();
            return;
        }

        // The app to search in: the one named ("... on Stremio", always listened for since 2.8) if it is
        // installed, else the default. A named app that isn't installed is said so in the bar.
        Targets.Target target = testTarget != null ? testTarget : ChooserActivity.current(this);
        testTarget = null;
        String note = null;
        Targets.Target openOnly = null; // a named app with no search: it is opened, nothing is searched
        Targets.Target named = SettingsModel.appNamesOn(null) ? Targets.named(heard) : null; // always on
        if (named != null) {
            if (ChooserActivity.isInstalled(this, named.packageName)) {
                if (named.mode == Targets.Mode.OPEN_ONLY) {
                    openOnly = named; // goes to Amazon's results below, or is opened if that fails
                } else {
                    target = named;
                }
                Log.i(TAG, "app named: " + named.name);
            } else {
                note = named.name + " isn't installed" + (target == null ? "" : ", searching in " + target.name);
                Log.i(TAG, note);
            }
        }

        boolean forTiviMate = target == Targets.TIVIMATE;
        String words = QueryCleaner.clean(heard, forTiviMate);
        boolean wantChannel = forTiviMate && QueryCleaner.endsWithChannel(heard);
        Log.i(TAG, "search words: \"" + words + "\"");
        if (words.isEmpty()) {
            endSession(false, QueryCleaner.MSG_NOT_CAUGHT);
            return;
        }
        final int mine = session;
        main.removeCallbacksAndMessages(null);
        if (QueryCleaner.isSettingsRequest(words)) {
            PendingSearch.dropGettingReady();
            openSettings();
            bar.hide();
        } else if (openOnly != null) {
            PendingSearch.dropGettingReady();
            if (openAmazonResults(words)) {
                Log.i(TAG, "opened Amazon search for \"" + words + "\" (" + openOnly.name + " has no search)");
                bar.showMessage(openOnly.name + " can't be searched from here, showing Amazon's results");
            } else {
                bar.showMessage(openApp(openOnly) ? openOnly.name + " can't be searched from here, opened it for you"
                        : "Couldn't open " + openOnly.name);
            }
        } else {
            if (target != Targets.TIVIMATE) PendingSearch.dropGettingReady(); // "... on stremio", etc.
            if (target != null && target.checksTitles()) {
                // Stremio, Nuvio and WuPlay: put a mis-heard title right if it is close to one searched before.
                TitleFixer.Decision d = TitleFixer.decide(words, otherGuesses(candidates), knownTitles());
                active = false;
                released = false;
                if (d.action == TitleFixer.Action.CHECK) {
                    checkThenSearch(mine, target, d, note);
                } else {
                    searchTitle(mine, target, words, d, note);
                }
                return;
            }
            Targets.Target opened = openTarget(target, words, wantChannel);
            if (note != null && opened != null) {
                bar.showMessage(note);
            } else {
                showTargetResult(opened);
            }
        }
        active = false;
        released = false;
        lingerThenHide(mine);
    }

    private void lingerThenHide(final int mine) {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (session == mine && !active) bar.hide();
            }
        }, BAR_LINGER_MS);
    }

    // ----- checking the heard title against titles searched for before -----

    /** The recogniser's other guesses, cleaned the same way as the first; empty ones left out. */
    private static List<String> otherGuesses(List<String> candidates) {
        List<String> out = new ArrayList<>();
        for (int i = 1; i < candidates.size(); i++) {
            String g = QueryCleaner.clean(candidates.get(i), false);
            if (!g.isEmpty()) out.add(g);
        }
        return out;
    }

    private List<TitleFixer.Known> knownTitles() {
        synchronized (knownLock) {
            if (known == null) {
                String text = null;
                try {
                    File f = new File(Updater.dir(this), KNOWN_FILE);
                    if (f.isFile()) text = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "could not read the known titles", e);
                }
                known = TitleFixer.parse(text);
            }
            return known;
        }
    }

    /** Adds a title (or moves it to the front) and saves the list. */
    private void rememberTitle(String name, TitleFixer.Known used) {
        synchronized (knownLock) {
            List<TitleFixer.Known> now = knownTitles();
            known = name != null ? TitleFixer.remember(now, name) : TitleFixer.touch(now, used);
            try {
                File dir = Updater.dir(this);
                File tmp = new File(dir, KNOWN_FILE + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(TitleFixer.format(known).getBytes(StandardCharsets.UTF_8));
                }
                if (!tmp.renameTo(new File(dir, KNOWN_FILE))) Log.w(TAG, "could not save the known titles");
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "could not save the known titles", e);
            }
        }
    }

    /**
     * The heard words are close to a known title, so the catalogue decides. Off the main thread; the
     * bar stays on "Searching" meanwhile, and the answer is used only if it is still the same press.
     */
    private void checkThenSearch(final int mine, final Targets.Target target, final TitleFixer.Decision d, final String note) {
        bar.showSearching();
        main.removeCallbacksAndMessages(null);
        Log.i(TAG, "checking \"" + d.search + "\" in the catalogue (near a title searched before, " + d.rule + ")");
        new Thread(new Runnable() {
            @Override
            public void run() {
                TitleFixer.Decision answer;
                try {
                    ResultsActivity.Answer a = ResultsActivity.quickLookup(d.search, TitleFixer.LOOKUP_BUDGET_MS);
                    answer = TitleFixer.resolve(d.search, d.near, d.rule, namesOf(a), a.films != null && a.shows != null);
                } catch (RuntimeException e) {
                    Log.w(TAG, "catalogue check failed: " + e);
                    answer = TitleFixer.resolve(d.search, d.near, d.rule, null, false);
                }
                final TitleFixer.Decision result = answer;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed || session != mine || active) {
                            Log.i(TAG, "catalogue answer dropped, a newer press has taken over");
                            return;
                        }
                        searchTitle(mine, target, d.search, result, note);
                    }
                });
            }
        }, "title-check").start();
    }

    private static List<String> namesOf(ResultsActivity.Answer a) {
        List<String> names = new ArrayList<>();
        if (a.films != null) for (ResultRanker.Item i : a.films) names.add(i.name);
        if (a.shows != null) for (ResultRanker.Item i : a.shows) names.add(i.name);
        return names;
    }

    /** Opens the app's search for what the decision says, tells the user if it differs from what was heard. */
    private void searchTitle(int mine, Targets.Target target, String heardWords, TitleFixer.Decision d, String note) {
        String words = d.search;
        if (d.corrected) Log.i(TAG, "corrected: \"" + heardWords + "\" -> \"" + words + "\" (" + d.rule + ")");
        if (d.remember != null || d.used != null) rememberTitle(d.remember, d.used);
        Targets.Target opened = openTarget(target, words, false);
        if (note != null && opened != null) {
            bar.showMessage(note);
        } else if (d.corrected && opened != null && target.mode == Targets.Mode.APP_SEARCH) {
            bar.showSearching("Searching for \"" + words + "\"");
        } else {
            showTargetResult(opened);
        }
        active = false;
        released = false;
        lingerThenHide(mine);
        if (d.learn) learnInBackground(words);
    }

    /**
     * Words that went out as heard and are not known yet: ask the catalogue afterwards, and keep the
     * name only if it has a title with exactly that name. One at a time; failures are silent.
     */
    private void learnInBackground(final String words) {
        if (!learning.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ResultsActivity.Answer a = ResultsActivity.quickLookup(words, 4000);
                    String name = TitleFixer.equalName(words, namesOf(a));
                    if (name != null) {
                        rememberTitle(name, null);
                        Log.i(TAG, "learned a title: \"" + name + "\"");
                    }
                } catch (RuntimeException e) {
                    // silent
                } finally {
                    learning.set(false);
                }
            }
        }, "title-learn").start();
    }

    private void showTargetResult(Targets.Target target) {
        if (target == null) {
            bar.showMessage("No app to search in");
        } else if (target.mode == Targets.Mode.PICK_LIST || target.mode == Targets.Mode.AMAZON_SEARCH) {
            bar.hide(); // the pick-list and Amazon's screen show their own "Searching for …"
        } else if (target.mode == Targets.Mode.TYPE_IN_APP && TiviMateHelper.connected()) {
            bar.hide(); // TiviMate's helper shows its own "Searching TiviMate for ..." card
        } else {
            bar.showSearching();
        }
    }

    /** "Voice Search settings": opens the screen for choosing the app, from whatever screen is showing. */
    private void openSettings() {
        Intent open = new Intent(this, ChooserActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        try {
            startActivity(open);
            Log.i(TAG, "opened settings");
        } catch (RuntimeException e) {
            Log.e(TAG, "could not open settings", e);
        }
    }

    /**
     * A bare "Alexa": asks the add-on's root script (through a file in the shared folder, the way
     * update requests go) to give the voice button back to Alexa. Her text input can't be reached
     * from here, so the next press, not this one, goes to her; the script takes the button back
     * after about 15 seconds.
     */
    private void handOverToAlexa() {
        PendingSearch.dropGettingReady();
        main.removeCallbacksAndMessages(null);
        active = false;
        released = false;
        final int mine = session;
        boolean sent = false;
        try {
            File dir = Updater.dir(this);
            File tmp = new File(dir, "alexa.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write("alexa\n".getBytes(StandardCharsets.UTF_8));
            }
            sent = tmp.renameTo(new File(dir, "alexa"));
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "could not ask for the Alexa hand-off", e);
        }
        long showMs = BAR_LINGER_MS;
        if (sent) {
            Log.i(TAG, "Alexa hand-off requested");
            bar.showMessage("Hold the button again and ask Alexa");
            showMs = ALEXA_WINDOW_MS;
        } else {
            bar.showMessage("Couldn't hand over to Alexa");
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (session == mine && !active) bar.hide();
            }
        }, showMs);
    }

    /**
     * Opens Amazon's own results screen for the words, from any screen. It needs the platform
     * permission SHOW_SEARCH_RESULTS (on the add-on's system whitelist); false if Android refuses.
     * The extras are the ones its search loader reads: "term" (what to search), "text" (what the
     * screen shows) and "source" (one of its SearchSource names).
     */
    private boolean openAmazonResults(String words) {
        Intent open = new Intent().setComponent(AMAZON_RESULTS)
                .putExtra("term", words).putExtra("text", words).putExtra("source", "TEXT")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(open);
            timing("Amazon results screen asked for");
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "could not open Amazon's search results", e);
            return false;
        }
    }

    /** Opens an app on its home screen (for apps with no search). False if it couldn't be opened. */
    private boolean openApp(Targets.Target app) {
        Intent open = getPackageManager().getLeanbackLaunchIntentForPackage(app.packageName);
        if (open == null) open = getPackageManager().getLaunchIntentForPackage(app.packageName);
        if (open == null) {
            Log.w(TAG, "no launcher entry for " + app.name);
            return false;
        }
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(open);
            Log.i(TAG, "opened " + app.name + " (no search)");
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "could not open " + app.name, e);
            return false;
        }
    }

    /** Opens the app's results for the words. Returns the app, or null if there is none to open. */
    private Targets.Target openTarget(Targets.Target target, String words, boolean wantChannel) {
        if (target == null) {
            Log.w(TAG, "no supported app installed");
            return null;
        }
        Intent open;
        if (target.mode == Targets.Mode.TYPE_IN_APP) {
            // No link for this app: open its main screen; the TiviMate helper (an accessibility
            // service limited to TiviMate) then takes the waiting words to its Search screen.
            open = new Intent().setComponent(new ComponentName(target.packageName, TIVIMATE_MAIN));
            PendingSearch.fill(words, System.currentTimeMillis(), wantChannel);
            // The script keeps the TiviMate helper on only while TiviMate is the published app. If it
            // was reached by name, publish it for a minute, then put the default back.
            later.removeCallbacks(republishDefault);
            if (target != ChooserActivity.current(this)) {
                ChooserActivity.publishActiveTarget(this, target);
                later.postDelayed(republishDefault, BY_NAME_HELPER_MS);
            }
        } else if (target.mode == Targets.Mode.AMAZON_SEARCH) {
            if (!openAmazonResults(words)) return null;
            Log.i(TAG, "opened Amazon search for \"" + words + "\"");
            return target;
        } else if (target.mode == Targets.Mode.APP_SEARCH) {
            Uri uri = Uri.parse(target.searchLink + Uri.encode(words));
            open = new Intent(Intent.ACTION_VIEW, uri).setPackage(target.packageName);
        } else {
            open = new Intent(this, ResultsActivity.class)
                    .putExtra(ResultsActivity.EXTRA_WORDS, words)
                    .putExtra(ResultsActivity.EXTRA_TARGET, target.id)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
        }
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(open);
            if (target.mode == Targets.Mode.APP_SEARCH) timing("link sent to " + target.name);
            timing("app opened (" + target.name + ")");
            if (target.mode == Targets.Mode.TYPE_IN_APP) {
                timing("TiviMate opened");
                TiviMateHelper.kick();
            }
            Log.i(TAG, "opened " + target.name + " for \"" + words + "\"");
        } catch (RuntimeException e) {
            Log.e(TAG, "could not open " + target.name, e);
        }
        return target;
    }

    private static String errorName(int code) {
        switch (code) {
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "NETWORK_TIMEOUT";
            case SpeechRecognizer.ERROR_NETWORK: return "NETWORK";
            case SpeechRecognizer.ERROR_AUDIO: return "AUDIO";
            case SpeechRecognizer.ERROR_SERVER: return "SERVER";
            case SpeechRecognizer.ERROR_CLIENT: return "CLIENT";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "SPEECH_TIMEOUT";
            case SpeechRecognizer.ERROR_NO_MATCH: return "NO_MATCH";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "RECOGNIZER_BUSY";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "INSUFFICIENT_PERMISSIONS";
            default: return "UNKNOWN";
        }
    }

    private class Listener implements RecognitionListener {
        /** The recogniser this listener was made for; callbacks from any other one are ignored. */
        SpeechRecognizer owner;
        private boolean warned = false;

        private boolean stale() {
            if (owner == recognizer) return false;
            if (!warned) {
                warned = true;
                Log.i(TAG, "ignoring a callback from a recogniser that is no longer current");
            }
            return true;
        }

        @Override public void onReadyForSpeech(Bundle params) { if (!stale()) Log.i(TAG, "recogniser: ready for speech"); }
        @Override public void onBeginningOfSpeech() { if (!stale()) Log.i(TAG, "recogniser: speech began"); }
        @Override public void onRmsChanged(float rmsdB) { }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() { if (!stale()) Log.i(TAG, "recogniser: speech ended"); }
        @Override public void onEvent(int eventType, Bundle params) { }

        @Override
        public void onPartialResults(Bundle partialResults) {
            if (stale()) return;
            ArrayList<String> p = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            Log.i(TAG, "recogniser: partial " + p);
        }

        @Override
        public void onError(int error) {
            if (stale()) return;
            Log.w(TAG, "recogniser error " + error + " (" + errorName(error) + ")");
            if (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT && active && !released && !retried && pressEvent != null) {
                // Amazon's service sometimes gives up before any sound arrives while the button is still held.
                retried = true;
                Log.i(TAG, "speech timeout while the button is held, listening again");
                destroyRecognizer();
                try {
                    startRecognizer(pressEvent);
                } catch (RuntimeException e) {
                    Log.e(TAG, "could not listen again", e);
                    endSession(true, "Voice service not available");
                }
                return;
            }
            // After an error the connection may be dead; start fresh next time.
            // Only a press still waiting gets a message.
            if (!active) {
                // A late error from a press that is already done (or waiting on the catalogue): stay
                // quiet and leave the bar and its timers alone, just start clean next time.
                destroyRecognizer();
                return;
            }
            endSession(false, errorMessage(error));
            destroyRecognizer();
        }

        @Override
        public void onResults(Bundle results) {
            if (stale()) return;
            if (!active) {
                Log.i(TAG, "result arrived with no press waiting, ignored");
                return;
            }
            handleResult(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
        }
    }
}
