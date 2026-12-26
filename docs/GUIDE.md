# Voice Search: the full guide

[← Back to the front page](../README.md)

Everything from the front page in full, plus how it works.

## Every feature, explained

![The settings screen: an app tile for each app, one Continue Watching switch and four links](settings.png)

![The bar while the voice button is held](listening.png)

![The bar after the button is released](searching.png)

Hold the voice button on a rooted Fire TV Stick's remote, say a title (or, in TiviMate, a channel; with or without "play"), and your streaming app opens on the results for it. No Alexa conversation and no Amazon results screen in between (unless you ask for Amazon's). Works with **Stremio**, **Nuvio**, **WuPlay**, **TiviMate** (channels, films and series; experimental), **SmartTube** and **Metrolist** (music); you choose the usual one in the **Voice Search** app, and you can say **"on <app>"** to pick another for one search: "Bluey on SmartTube". Apps that have no search of their own (Netflix, Disney+, BBC iPlayer, Channel 4, My5, Prime Video), and Amazon's YouTube app (it opens on a profile's home page, so a search link is lost), are sent to **Amazon's own results screen**, which lists matches from all your apps. Saying just **"Alexa"** hands the next press of the button to real Alexa. It also keeps up to six (three to start with) **Continue Watching** cards for the apps it covers on Amazon's home screen, next to Amazon's own (see [Continue Watching](#continue-watching-in-detail)).

### Why

On a stock stick the voice button belongs to Alexa. Say a plain title and you land on Amazon's own results screen. Say "play" and a title, and Alexa asks which service to use. If Stremio, Nuvio, WuPlay or TiviMate is where you watch, none of that gets you there.

### What it does

- **Hold the voice button:** a bar appears along the bottom of the screen and Alexa's usual listening sounds play. Whatever is playing is asked to go quiet while you speak (Voice Search asks Android for the sound for a moment and gives it back as soon as your words arrive; whether the programme pauses, turns itself down or carries on is up to its app). If you let go too soon to have said anything, the bar says "Hold the button while you speak".
- **Let go:** lead-ins and tails such as "play", "watch", "search for" and "on Stremio" are dropped, and the words left are searched in your chosen app, or in the app you named at the end ("Bluey on Stremio", "Peppa Pig on SmartTube", "Frozen in Nuvio"). The chosen app:
  - **Stremio** opens on its own search results.
  - **Nuvio** has no way for another app to start a search, so a row of matching posters appears instead (films and TV together, best matches first). Pick one with the remote and Nuvio opens on it. Back closes the row.
  - **WuPlay** works the same way as Nuvio: pick from the row of posters and WuPlay opens on it. With more than one WuPlay profile, WuPlay may ask who's watching first.
  - **SmartTube** opens on its own search results (`https://www.youtube.com/results?search_query=<words>`).
  - **Metrolist** (music) opens on its own search results (`https://music.youtube.com/search?q=<words>`, sent to Metrolist only).
  - **Amazon search** opens Amazon's own results screen, which lists matches from all your apps (including Netflix, Disney+ and the rest). It needs one extra permission, see below.
  - **TiviMate** (experimental) has no search link, so Voice Search opens TiviMate, goes to TiviMate's own **Search** screen, types your words in, and highlights the best result (films and series first, the title that best matches your words; say "... channel", for example "Bluey channel", to get the live channel instead); press OK to play it. One search covers live channels, films and series (TiviMate shows them in Channels, Movies and Shows rows). It works from any screen. While you are still talking it gets TiviMate ready (opens it and takes it to its menu), so the best match is highlighted about a second after you stop; a dark card, "Searching TiviMate for 'bluey'…", covers the screen while it works, so you see one change instead of TiviMate's screens flicking past. It does this only when nothing's playing: a channel that is playing, or another app such as Netflix, is never left (it then starts after you speak, still quicker than before). A spoken "channel" at the end is dropped ("sky news channel" searches "sky news"), because TiviMate's search wouldn't find the extra word. If TiviMate's screens change in an update, it may stop short of the Search screen; nothing breaks, you just land in TiviMate. **Tip:** in TiviMate's own settings, under **General**, turn off **Turn on last channel on app start** (it's on by default). TiviMate then opens on its menu instead of starting a channel, so a search is smoother and doesn't leave a channel playing.
- **Choosing the app:** open the **Voice Search** tile in Your Apps & Channels, or hold the voice button and say **"Voice settings"** (or "Voice Search settings"). The screen is one page: a **tile** for each supported app that is installed (with the app's own icon), plus **Amazon** search, which is always there. An app that is switched off (disabled) gets no tile, the same as one that isn't installed. Press a tile and the choice is saved at once; the picked tile is ticked and outlined in blue, and the one under the remote's cursor has a thick white edge. Back closes the screen. If you never choose, it uses whichever supported app is installed (Stremio first, then Nuvio, WuPlay, TiviMate, SmartTube, Metrolist; Amazon search is only used when you choose it). If the app you chose is removed, it falls back the same way.
- **Support:** the **☕ Support** link at the bottom of the settings screen opens a screen with a QR code (and the address) for my Buy Me a Coffee page, to scan with a phone. It only draws the code: nothing is sent and nothing goes over the network.
- **Saying the app's name:** always on (2.8 removed its switch). "Bluey on SmartTube" searches SmartTube whatever app you chose. If you name an app that isn't installed, the bar says so ("Stremio isn't installed, searching in Nuvio") and your chosen app is used. If you name an app with no search ("Bluey on Netflix", Disney+, BBC iPlayer, Channel 4 / All 4, My5, YouTube, Prime Video, Amazon), Amazon's results screen opens for it, and the bar says "Netflix can't be searched from here, showing Amazon's results" (if that can't be opened, the app itself is opened instead). For SmartTube, an alternative YouTube client, say "on SmartTube". Speech-to-text spellings such as "smart tube", "tivi mate", "metro list" and "woo play" are understood.
- **Saying "Alexa":** a bare "Alexa" (or "Hey Alexa") gives the **next** press of the button to real Alexa: the bar says "Hold the button again and ask Alexa". For 15 seconds the button is Alexa's, then it is Voice Search's again. (Alexa's own text input can't be reached from another app, so it has to be the next press.) Anything else you say after "Alexa" ("Alexa play Bluey") is just searched, as before.
- **Say nothing:** the bar says "Didn't catch that. Try again" for a few seconds, and nothing else happens.
- **If the app stops running:** the button goes back to Alexa within about 10 seconds, and the app is restarted.

## Continue Watching in detail

From 2.8, Voice Search also puts up to **six cards** (three to start with; you choose, from 2.9.1) at the front of the **Continue watching** row on Amazon's home screen, ahead of Amazon's own. A card shows the title (with "S2 E5" for an episode) on a wide picture; press it and the title opens or resumes in its app. Holding the card's menu button offers **Remove from Continue Watching**.

- **Which apps:** Stremio, Nuvio, SmartTube, TiviMate and WuPlay, when they are installed and switched on. Other apps are never read.
- **Which titles:** the most recently watched across the apps that are switched on, as many as you chose (three to start with; TiviMate at most one, and it shows the last channel you had on). A series shows its next episode once the current one is nearly finished (95%; Nuvio 90%), otherwise the episode you are part-way through; a finished film shows nothing; anything started for under 30 seconds doesn't count; a title not watched for longer than the days you chose (30 to start with) drops off; a title you removed stays hidden until you watch it again.
- **The Continue Watching page:** from 2.9.1 the **Continue Watching** row on the settings screen opens its own page (the row still shows On or Off). It has, in this order: **Continue Watching** On/Off (Off takes the cards away again within a minute; Amazon's own cards stay); **Cards on the home screen**, 1 to 6 (3 to start with; each press goes up one, and 6 goes back to 1); **Hide titles not watched for**, 3, 7, 14 or 30 days (30 to start with); and one **On/Off tile for each covered app that is installed** (all On to start with; an app that isn't installed has no tile). Every press is saved at once and the row follows within about a minute. A line at the bottom says what the row is doing: **Last updated 09:27 · 3 cards**, **Waiting: Amazon's Continue watching row is missing right now**, or **Paused: Amazon's home screen changed**.
- **When Amazon's row is missing:** Voice Search only adds its cards into Amazon's own **Continue watching** row and never creates that row. Amazon sometimes drops the row from its saved copy for a while (for example overnight) and downloads it again later; until it is back there is nowhere to put the cards, so the page says **Waiting** and the cards come back on their own when the row does. To keep the stick quiet meanwhile, there are no timed retries: once a minute the script looks only at whether Amazon's saved files have changed, and runs again when they have, at most once in 5 minutes, then 10, 20 and 30 minutes while the row keeps being missing (it also still checks when the stick sleeps or wakes, when you leave the home screen, and every 30 minutes). Watching a new title or moving a position doesn't cause a run while the row is missing. A run that finds the row missing and has cards saved from before stops there, without reading any history or fetching anything, and only asks Amazon to download the row.
- **When it updates:** only while the home screen isn't showing (Amazon's home screen only notices changes made behind its back): when the stick goes to sleep or wakes, shortly after you change the switch or remove a card, and shortly after a covered app saves a different title or episode, which a script checks every 15 seconds. The minutes left on a card are refreshed every 15 minutes while you watch, and when the screen goes off, so they can be up to about 15 minutes behind. The cards are also put back within seconds of Amazon throwing its row away (about 5 seconds after), and when you leave the home screen for an app (about 15 seconds after, if Amazon has saved anything since). While the screen is on, the runs that can wait are put off while the stick is busy (free swap nearly gone, or an app switched in the last 15 seconds) for up to 3 minutes; going to sleep, waking, removing a card and changing a setting are never put off for that. The script knows by following two tags in the system log (`MediaBrowseCacheContext` and `wm_pause_activity`) with one background reader, which it stops when Continue Watching is Off (unless the memory log, under Privacy below, is on); it keeps nothing but the fact that each happened (and, from the second tag, that an app was switched). If Amazon changes how its home screen stores the row, Voice Search stops writing and the settings screen says **paused**.

## Voice typing in keyboards

From 2.9, **Voice typing in keyboards On/Off** on the settings screen (Off to start with). While it is On and Amazon's on-screen keyboard is showing, for example in a search box, Voice Search leaves the voice button with Fire TV, so Fire TV's own voice typing can fill the box. About 2 seconds after the keyboard closes, the button comes back to Voice Search.

- **Where it works:** only where Amazon's keyboard itself offers voice typing, which depends on the Fire TV's language and region (on the UK test stick Amazon's keyboard refuses it, so there nothing changes). Apps that draw their own keyboard, like YouTube, aren't affected. Pressing the button within about a second of the keyboard opening may still start a Voice Search.
- **How it knows:** while the switch is On, the add-on script follows the keyboard's own "shown" and "hidden" lines in the system log (tag `IME-FireTVIME` only) with one background reader, and stops it when the switch is Off. It keeps only the latest "shown" or "hidden" in a file of its own; nothing is sent.

## Privacy: what it reads, writes and sends

What it reads and writes, from the code (`cw/`, run as root by the add-on's `service.sh`):

- **It reads** each covered app's own record of what you watched, on the stick only: Stremio's `shared_prefs/core.xml`; Nuvio's `watch_progress_recent_preferences.preferences_pb`; WuPlay's `library.preferences_pb`; SmartTube's newest `*_state_updater_data` in `files/app_prefs`; and TiviMate's `TvPlayer.db`, opened read-only for the channel last played. It uses only titles, episodes, positions and picture addresses; stream addresses, logins and playlists are never used. An app that isn't installed, or is disabled, isn't looked at at all.
- **It writes** the Continue watching row in Amazon's home screen app: one saved cache file (`databases/mbcache.db`), where it adds, updates and removes only its own records, and then sends the home screen Amazon's own "row changed" signal so it redraws. It doesn't restart, patch or disable the home screen app and changes nothing else in it. Amazon's cards are kept as they are.
- **Where the pictures come from:** the helper draws each card's picture on the stick (the title's artwork with its logo, else the title in letters, else the poster on a blurred copy of itself) and saves it as a small JPEG in `Documents/vs_cw` in shared storage, which is where the home screen app can read it (any app on the stick can read that folder). The artwork is downloaded from the address the app itself saved for the title, falling back to Stremio's picture service (`images.metahub.space`, by the title's IMDb id); SmartTube videos use YouTube's own thumbnails (`i.ytimg.com`), and TiviMate its own channel logo address.
- **What goes over the network:** the pictures above, and for "next episode" the title's public IMDb id to Cinemeta (`v3-cinemeta.strem.io`), the same catalogue the pick-list uses. Your history itself is never uploaded, and no account or stream address is sent, but the picture servers (`images.metahub.space`, `i.ytimg.com`, and whatever host an app saved a picture on) and Cinemeta see requests for the titles on your cards.
- **What opening Help uploads:** the log, to [dpaste.com](https://dpaste.com), a free paste site that needs no account. It holds the device facts (stick model, Fire OS and app versions, language, which supported apps are installed), the add-on script's log, the app's recent log (**including what was said to the remote**) and, in beta builds, the keyboard voice-typing log. Addresses (IP, MAC), e-mail addresses, serial numbers, account or user names, tokens and Amazon account ids are taken out first. dpaste.com deletes the paste after 14 days. Anyone who has the link can read it, and the link is only on the TV screen and the phone that scans it. Your phone then opens a small page on this project's GitHub Pages site (`docs/log/index.html`); the paste's id is in the part of the address after `#`, which a browser never sends to any server, and the page stores nothing and has no tracking.
- **A memory log, only if you switch it on:** for finding out what closes apps on a stick. It is off unless a root user creates the file `/data/adb/stremio_voice_memlog` (delete it to stop). The add-on script then writes `/data/adb/stremio_voice_mem.log`, which only root can read (at most about 10 MB with the one older copy): memory figures around each Continue Watching run and every 5 minutes while the screen is on, the processes holding most memory, and the system log's lines about apps starting, closing, crashing and coming to the front (while it is on, the script's system-log reader keeps running even with Continue Watching Off). It is never uploaded, is not part of Help or Save log, and removing the add-on deletes it.
- **What Amazon's home screen can see:** the card titles and pictures (they are on its own row), and each card's link, which holds only an opaque id: no stream address, no login. Which title and app that id means is kept in Voice Search's own private folder and looked up when you press the card.

The helper, the spoken words sent to Cinemeta and the update checks are covered under [Before you install](#before-you-install).

## Before you install

- **It installs a privileged system app.** On firmware that differs from the tested one it may do nothing, or the stick may fail to finish booting. Know your way back first: Magisk switches every module off after two failed boots in a row (switch your other modules back on afterwards); over adb as root, create `/data/adb/modules/stremio_voice/remove` and restart; or remove the module folder from recovery.
- **It takes over the voice button.** While it runs, Alexa voice commands from the remote do not work, except for 15 seconds after you say "Alexa" on its own.
- **For Amazon search it asks for one more system permission,** `com.amazon.tv.launcher.permission.SHOW_SEARCH_RESULTS`, which lets it open Amazon's own search results screen. It is a platform permission that only system apps on the add-on's whitelist (`privapp-permissions-com.metaljay.stremiovoice.xml`) can hold. Both the app's manifest and that whitelist must list it, because on this firmware a system app asking for a privileged permission that is not whitelisted stops the stick booting; `build.sh` fails the build if the two ever disagree.
- **It relies on undocumented Fire OS behaviour.** A system update can break it.
- **Any app on the stick can start a listening session,** because the button broadcast it listens for is not protected. The words it hears are written to the system log.
- **For TiviMate it turns on a small accessibility helper.** Typing into another app's screen is what Android's accessibility feature is for, and there is no other way into TiviMate. The helper (`TiviMateHelper`) gets events from TiviMate only (Android filters them), and it reads nothing on screen unless TiviMate is in front (the one exception: when you press the voice button with TiviMate chosen, it reads only the *name* of the app in front, to decide whether TiviMate may get ready early). It asks for no extra permission. The add-on switches it on only while TiviMate is the app Voice Search is using, which is the one you chose, or the first installed one if you haven't chosen (it adds one entry to Android's `enabled_accessibility_services` and, if that was the only one, puts `accessibility_enabled` back to what it was) and switches it off when that changes to another app. It acts only from when you press the button until 10 seconds after you speak, and does nothing the rest of the time. (If you say "on TiviMate" while another app is chosen, the helper is switched on for a minute, then off again.) Fire OS may show it in Settings, Accessibility.
- **Opening "Help" uploads your log.** The log (device facts and the recent log, with the words you said, private details taken out) goes to dpaste.com, which deletes it after 14 days, and the screen shows a QR code for it. Nothing is posted on GitHub unless you paste the link there yourself. See [Reporting a problem](#reporting-a-problem) and [Privacy](#privacy-what-it-reads-writes-and-sends).
- **Continue Watching writes to Amazon's home screen's saved row** (one cache file in the home screen app's storage, only its own cards) and reads what Stremio, Nuvio, WuPlay, SmartTube and TiviMate saved about what you watched, on the stick only. Switch it off any time with **Continue Watching** on the settings screen. See [Continue Watching](#continue-watching-in-detail).
- **With Stremio, Nuvio or WuPlay, the spoken words are checked against Cinemeta** (`v3-cinemeta.strem.io`, the free catalogue Stremio itself uses). With Nuvio or WuPlay that is how matching titles are found. With all three it is also how a mis-heard title is corrected to one you have searched for before ("Grandpa SquarePants" becomes "SpongeBob SquarePants"): the app keeps a short list (up to 200) of titles you have searched for, in its own files on the stick, and never uploads it. When what was heard is close to a title on that list, Cinemeta is asked whether the heard words are a real title; if it has never heard of them, the one you searched for before is used, and the bar says what is being searched. Cinemeta sees only those words, with no account or other detail. Clearing the app's data (Settings, Applications, Voice Search, Clear data) empties the list.
- **It checks GitHub for updates** (`api.github.com`, nothing else, nothing sent about you). Switch that off any time with **Check for updates** on the Updates screen. See [Updates](#updates).

## Tested on

| Device | Fire OS | Magisk | Stremio | Nuvio | WuPlay | TiviMate | Language |
|---|---|---|---|---|---|---|---|
| Fire TV Stick 4K Max (2nd gen), AFTKRT / karat | 8.1.8.5 | 31.1 | 1.12.0 (`com.stremio.one`) | 1.1.0 (`com.nuvio.tv`, 32-bit build) | 0.9.5-beta (`app.wuplay.androidtv`, 32-bit build) | 5.3.3 (`ar.tvplayer.tv`) | English (UK) |

Nothing else has been tested. Reports from other devices and Fire OS versions are welcome.

## Installing

You need a rooted Fire TV with Magisk (see [Root your Fire TV](../README.md#root-your-fire-tv)), and at least one of Stremio, Nuvio, WuPlay, TiviMate, SmartTube or Metrolist for Android TV (Amazon search needs none). The Fire TV Stick 4K Max runs 32-bit apps only, so use Nuvio's `armeabi-v7a` build there (WuPlay has one download that holds both 32- and 64-bit code, and the stick picks the 32-bit part itself).

### The easy way: the Voice Search setup app

1. Install the **Voice Search** app: from OpenShelf, or sideload `VoiceSearch.apk` from the [latest release](https://github.com/metaljay/firetv-voice-search/releases/latest).
2. Open it and follow the screens. It explains that it needs root, then asks Magisk for permission (with **Magisk 31.1 and later**, first open Magisk, go to the **Superuser** tab, press **+** and switch on **Voice Search**, because newer Magisk no longer asks; older Magisk asks on screen after you press the button that says so, so choose **Grant**), warns you what it will do and how to undo it, checks your stick against the one it was tested on, downloads the add-on from this project's GitHub release, checks that it is genuine (it must be signed with the same key as the setup app itself), and hands it to Magisk to install. Choose **Restart now**, or **Later**; Voice Search starts after the restart.
3. Without root it installs nothing and shows a QR code to the [root guide](../README.md#root-your-fire-tv) below.

The setup app asks for the internet permission only, to download from GitHub. Afterwards its tile opens Voice Search's settings, where **Remove** takes it away again.

### The other way: the Magisk zip by hand

Use the module zip (`voice_search.zip`) from a release, or build it yourself as described below. GitHub's automatic source zip is not a module.

In the Magisk app: Modules, Install from storage, pick the zip, restart. Or over adb:

```bash
ADB="adb -s <stick-address>:5555"
$ADB push voice_search.zip /data/local/tmp/
$ADB shell 'su -c "magisk --install-module /data/local/tmp/voice_search.zip"'
$ADB reboot
```

Give it about a minute after the restart, then hold the voice button.

## Updates

From version 2.3 Voice Search can update itself. **Install 2.3 by hand once, as above; after that, updates come from inside the app.** (If you are on 2.2 or older, install 2.3 by hand one last time.)

Open the settings screen (the **Voice Search** tile, or say "Voice settings") and choose **Updates**. When an update is waiting, an **Update ready** button also appears at the top of the settings screen and opens the same page.

- **Checking:** the **Check for updates** row shows how often Voice Search looks: **Daily**, **Weekly** (to start with), **Monthly** or **Off**. Press it to go to the next one, round and round. The page also shows the installed version and when it last checked. **Check now** always works. With no connection, scheduled checks stay quiet and try again later; Check now says it couldn't check.
- **How you hear about one:** Fire OS shows no pop-up for an app's notification (they only collect in its Notification Center), so a short banner appears along the bottom of the screen ("Voice Search 2.3.1 is ready…"), a card is added to the Notification Center, and the settings screen shows **Update ready**. Nothing is installed until you choose.
- **The offer:** a plain summary of what changed, **Install**, and **Skip this version**. Press Back to leave it for later. Skip hides that version (no banner, no **Update ready**) until a later one comes out; **Check now** still shows it if you change your mind. A release whose notes start with "Urgent:" is called an urgent fix. Only full GitHub releases are offered, never pre-releases.
- **After installing:** choose **Restart now** or **Later**. The update isn't finished until the stick restarts, and the screens say so.
- **Go back:** the previous version is kept on the stick. **Go back to version X** restores it in one tap, offline, one step back, then asks for a restart. Your settings (which app to search in, whether to check) are kept both ways.
- **If a new version doesn't start,** the previous one is put back automatically and a notification says so. The stick never restarts by itself; restart when it suits you.

How it stays safe:

- The release zip is signed (as a jar) with the same key that signs the app. The app refuses a download unless every file in it is signed, nothing has been changed, nothing is missing or added, and the signer is exactly its own key. A failed or interrupted download installs nothing and leaves the working version alone.
- The app has no root and gets no new permission. It hands the checked zip to the add-on's `service.sh`, which runs as root: it checks the zip's SHA-256 again, keeps a copy of the current version, unpacks it with Magisk's own tools into a temporary folder, checks it there, and moves it into place in one step for Magisk to apply at the next restart (so a failed install never leaves a half-installed module), and, when you tap Restart now, restarts. Installing by hand through Magisk still works alongside.

## Removing

- **From the Voice Search app (easiest):** open Voice Search, choose **Remove**, confirm, then **Restart now** (or **Later**). Alexa gets the button back after the restart. Then you can uninstall the **Voice Search** app (`com.metaljay.voicesearchtile`) in Fire TV Settings, Applications; on its own it only offers to set the add-on up again. (While the add-on is installed, an uninstalled copy comes back at the next restart.) If the add-on is installed but switched off, the setup app's **Remove** does the same through Magisk.
- **Switch off:** create the file `/data/adb/modules/stremio_voice/disable` as root, then restart. Alexa has the button again and the app is gone. The Voice Search tile stays and opens the setup screens.
- **Switch back on:** delete that file and restart.
- **If TiviMate was the chosen app when you switched off this way,** the helper's entry stays in Android's accessibility list, and `accessibility_enabled` stays at 1 (the add-on can't clean up while it is off; the entry then points at an app that is gone, and does nothing). Switching the add-on back on and choosing another app removes it, and so does uninstalling (below).
- **Uninstall for good by hand:** create `/data/adb/modules/stremio_voice/remove` and restart, or remove it in the Magisk app. The helper's entry is taken out of the accessibility list for you (by `uninstall.sh`, shortly after that restart finishes booting). Then uninstall the **Voice Search** app as above.
- **If the stick won't start:** Magisk's safe mode switches every add-on off after two failed boots in a row.

## Reporting a problem

1. **Easiest: the button.** Open the settings screen (the **Voice Search** tile, or say "Voice settings") and choose **Help**. The stick uploads its log straight away (a few seconds) to dpaste.com, which deletes it after 14 days, and shows a QR code with the link in words beside it (for example `dpaste.com/AB12CD34`). Scan the code with your phone: a small page opens with a big **Copy link** button. Tap it, then paste the link into a GitHub issue or comment on this project's Issues page. The page also has **Open GitHub issues** and **New report**; New report opens a new issue with the link already in it, for you to read and post with **your own** GitHub account. The log holds your stick model, Fire OS version, language, app version, which supported apps are installed, the app chosen, and Voice Search's recent log, **including what was said to the remote**. Addresses (IP, MAC), e-mail addresses, serial numbers, account or user names, tokens and Amazon account ids are removed. Anyone with the link can read the log until it is deleted, so share it only where you want it read. Beta builds also have a **Save log** button, which writes the log to `Download/voice-search-log.txt` on the stick.
   If the upload fails (no internet, or dpaste.com is down), the screen says "Couldn't upload the log" and why, and shows the older kind of code instead: it opens a new GitHub issue with a shortened report in it (the device facts first, then the newest log lines, because a QR code holds only about 1,400 characters), for you to check and post yourself.
2. **Or open an issue yourself** on this repository's Issues page: the device, the full Fire OS version, the Magisk version, the module version, and what you did.
3. **Last resort:** the output of `adb logcat -s VoiceSearch VoiceSearchModule` from a failed attempt.

## How it works

1. Fire OS has a built-in switch, the system property `debug.alm.enable`. When it is `true`, a press of the voice button (key code 322) is sent out as a broadcast, `com.amazon.tv.alm.action.KEY_INFO`, once on button-down and once on button-up, instead of starting Alexa.
2. A small system app (`com.metaljay.stremiovoice`) listens for that broadcast. On button-down it starts the speech-to-text service that ships inside Alexa's own app, a standard Android `RecognitionService`, and shows the bar. On button-up it stops listening.
3. The words that come back are tidied (`QueryCleaner`: "Alexa, play Peppa Pig please" becomes `peppa pig`). Before that, for Stremio, Nuvio and WuPlay, `TitleFixer` compares them with the titles searched for before (kept in the app's `known_titles` file; it also looks at the recogniser's other guesses): a known title is searched at once, and words that are close to one but not equal (the known title inside them, half the words shared, or a similar spelling) are looked up in Cinemeta for up to 1.5 s, which decides between them and the known title. While you hold the button the service takes transient audio focus so the programme goes quiet, and if Amazon's speech service times out while the button is still held, it listens again once. For Stremio the words are opened with `stremio:///search?search=<words>`. For Nuvio, which only accepts links to one title, the pick-list (`ResultsActivity`) looks the words up in Cinemeta's film and series catalogues, orders them (`ResultRanker`: popularity first, with a small penalty for weaker name matches) and opens the chosen one with `nuvio://movie/<imdb id>` or `nuvio://series/<imdb id>` (WuPlay: `wuplay://movie/<imdb id>` or `wuplay://series/<imdb id>`).
4. The Magisk module installs the app in `priv-app`, because the speech service needs a `signature|privileged` permission, and runs a small watchdog every 10 seconds. While the app is alive it keeps the switch on. If the app dies, the switch goes off, Alexa gets the button back, and the app is restarted. The same script looks once a second for an `alexa` file the app leaves in its shared folder (when you say just "Alexa"): it switches the diversion off for 15 seconds, so the next press starts real Alexa, then switches it back on. The switch is read live, which is also why the watchdog's hand-back works at once.
   Which app gets a search: `Targets.named()` finds a trailing "on/in <app>" in what was said; `VoiceService` uses that app if it is installed, otherwise your chosen one (since 2.8 this is always on). Amazon's results screen (`com.amazon.tv.launcher/.deeplink.activity.SearchResultsDeepLinkActivityDI`) is started with the extras `term`, `text` and `source`.
5. TiviMate has no search link, so it is driven like a person with a remote, through the accessibility helper (`TiviMateHelper`; `res/xml/tivimate_helper.xml` makes Android send it events from TiviMate only, and the code reads the screen only while TiviMate is in front). The service puts the words in `PendingSearch` and opens TiviMate; the helper then, on each look at TiviMate's screen, does the first thing that fits: fills in the search box (`ACTION_SET_TEXT`, which never raises Amazon's on-screen keyboard), waits until TiviMate's results have settled (a Movies or Shows row has cards and 0.3 s of quiet, else 0.7 s of quiet, at most 3 s, because it adds its rows one at a time; `TiviMatePrewarm.readyToChoose`), then focuses the best card: `ResultChooser` prefers films and series over channels and picks the title that best matches your words (among equal matches, a plain "Sky News" before a prefixed one, then the stick's own country's "UK: Sky News" before other countries'), and saying "channel" at the end ("bluey channel") prefers the channel instead; or clicks the menu's Search item (only when the menu has the remote's focus); or presses Back, at most four times, to reach the menu (the next Back comes as soon as TiviMate's screen has changed, with 0.8 s as a fallback). When the voice button goes down with TiviMate chosen, the service puts a "getting ready" search in `PendingSearch`, opens TiviMate if needed and lets the helper take it to the menu with Search showing: it never clicks Search and never types before the words arrive, because clicking Search on an empty box raises Amazon's keyboard. The words then fill in the same search. `TiviMatePrewarm.shouldPrewarm` decides from the app in front and whether a channel is playing (plus a setting saved by an earlier version, if you had picked Always). A full-screen, non-focusable `TYPE_APPLICATION_OVERLAY` card covers the screen from the words arriving until the match is focused (no new permission). It gives up quietly after 10 seconds. `service.sh` adds or removes the helper's entry in the accessibility list (`a11y_list.sh`, tested with plain `sh`) whenever the chosen app changes, and removes it before staging "Go back" or an automatic revert, since older versions know nothing about it.
6. Amazon's home screen hides system apps, so the settings screen can't have a tile of its own. Voice Search therefore has a second, ordinary app, the **setup app** (`com.metaljay.voicesearchtile`, in `tile/`, built to `build/VoiceSearch.apk`). Being an ordinary APK, an app store can list it. With the add-on running, its tile opens the settings screen (`TileActivity`). Without it, it opens the setup screens (`SetupActivity`): it asks Magisk for root with `su -c id` (only after a button that says Magisk will ask), warns, checks the stick (`DeviceSupport`: the tested model and Fire OS line), downloads the release zip (`ReleaseFetch`, `AssetPicker`, shared with the main app), proves it genuine against its own signing certificate (`PackageVerifier`), and runs `magisk --install-module`. It asks for the internet permission only. The add-on also carries a copy, which `service.sh` installs at boot only when the setup app is missing or the copy has a higher version code (`tile_check.sh`, never a downgrade, because the app is also installed on its own). The system app has no home-screen entry of its own, so home screens that do show system apps list Voice Search once. Removing: the settings screen's **Remove** sends a `remove` request to `service.sh`, which creates Magisk's own `remove` file; the app itself never gets root.
7. Early in each boot, `post-fs-data.sh` clears Android's cached details for this app when the app file has changed. Without it, an updated module kept the old version's details: Android trusts its cache while the cache is newer than the app's folder, and through Magisk that folder shows the boot-time clock, which on Fire TV reads 1 Jan 2022.

8. Updates (`UpdatesActivity`, `Updater`, `UpdateJob`): a scheduled job asks GitHub for the latest release about every six hours, and `UpdateSchedule` decides whether a check is due (the Updates screen's frequency row steps through Daily, Weekly, Monthly and Off with `UpdateSchedule.next`; **Skip this version** is `Updater.skip`). `PackageVerifier` proves a download genuine before the app asks `service.sh` to install it; the two talk through a `request` and a `status` file in the app's private folder. After an update `service.sh` watches the new version's first two minutes and puts the old one back if the app never runs.

9. Continue Watching (`cw/`, built into `cw.dex`; `ContinueWatching`, `CwStatus` and `CardActivity` in the app): `service.sh` runs the helper as root when it is due (see [Continue Watching](#continue-watching-in-detail)). One run (`Runner`) reads the covered apps' history (`StremioReader`, `NuvioReader`, `WuPlayReader`, `SmartTubeReader`, `TiviMateReader`), picks at most the chosen number of titles, one to six (`CardPicker`, with `Config.maxCards` and `Config.expiryDays`), draws their pictures (`ArtComposer`), and hands the cards to `Engine`, which checks that Amazon's saved row looks as expected before `RowWriter` adds its own records to it and `AndroidSignal` sends the home screen Amazon's own "row changed" signal. The app keeps a private index of the cards; a card's link opens `CardActivity`, which looks the id up and opens the title in its app. The settings screen's Continue Watching row opens `CwSettingsActivity`, whose values are `cw_master`, `cw_max` (1 to 6), `cw_days` (3, 7, 14 or 30) and one `cw_app_<app>` per covered app in the app's preferences; `SettingsModel` holds their cycle orders and defaults.

There are no hooks, no Zygisk, and no patched or replaced Amazon files. Recognition uses whichever language Alexa is set to on the stick.

## Building it yourself

The build script was written on macOS and downloads nothing. It needs a JDK (25 by default; set `JAVA_HOME` to use another), Android build-tools 36.0.0 and `platforms/android-34` (set `ANDROID_HOME` if the SDK is not in `~/Library/Android/sdk`).

```bash
./build.sh test   # unit tests: word tidying, choosing and naming the app, "Alexa" detection, ordering results, versions, update schedule, release notes, update-zip checks, choosing the download, the accessibility-list edits, the boot-guard check
./build.sh        # tests, then build/StremioVoice.apk, the setup app build/VoiceSearch.apk (also build/VoiceSearchTile.apk, the same file) and build/voice_search.zip (signed; also copied to build/stremio_voice.zip, the old name)
```

The first build creates `debug.keystore` (git-ignored). Keep it: updates installed with `adb install -r` must be signed with the same key, and the self-updater only accepts a zip signed with it. If you build your own copy, your key signs your zips, so installs of your build update from your build only; set the repository address in `Updater.java` to your own GitHub project.

For quick changes to the app alone, with no restart once the module is in:

```bash
$ADB install -r build/StremioVoice.apk
```

### Checking it is alive

```bash
$ADB shell getprop debug.alm.enable        # true while the app is running
$ADB logcat -s VoiceSearch                      # what was heard and what was searched (the add-on's own lines: -s VoiceSearchModule)
```

### Adding another app

The supported apps are a list in `Targets.java`. An app can be added in one of three ways:

- **It has a search link** that takes words (like Stremio): add an entry with mode `APP_SEARCH` and the link.
- **It can only open one title by IMDb id** (like Nuvio): add an entry with mode `PICK_LIST`, and its title-link format in `Targets.titleLink()`.
- **It has no search at all** (like Netflix): add it to `NO_SEARCH` with its package; naming it sends the words to Amazon's results screen, or opens the app.
- **It has a search screen of its own but no link** (like TiviMate): mode `TYPE_IN_APP`. The words are typed into that screen by an accessibility helper like `TiviMateHelper`, which has to know the app's screens.

Give each entry the `spokenNames` people may say, lower case as speech-to-text writes them ("smart tube"). Pull requests are welcome; please add a case to `test/TargetsTest.java`.

### Layout

| Path | What |
|---|---|
| `build.sh` | test and build script (also runs the boot guard `check_whitelist.sh` and the token scan `check_no_tokens.sh`) |
| `app/` | the Android app (plain Java; the only library is the QR generator below) |
| `tile/` | the setup app: the home-screen tile, and the screens that install and remove the add-on |
| `test/` | plain-Java tests for `QueryCleaner`, `Targets`, `ResultRanker`, `ResultChooser`, `Versions`, `UpdateSchedule`, `SettingsModel` (the settings screen's tiles and switches), `ReleaseNotes`, `PackageVerifier` and `AssetPicker`, `Redactor` and `ReportBuilder`, plus plain-`sh` tests of the accessibility-list edits, the boot guard and the token scan |
| `module/` | the Magisk module: `module.prop`, `post-fs-data.sh`, `service.sh`, `a11y_list.sh`, `uninstall.sh`, the permission whitelist |
| `docs/` | screenshots |

## Notes for maintainers

Maintainers: the first paragraph of a release's notes is the summary the TV shows (about 300 characters), so write it for the person holding the remote. Attach `build/voice_search.zip` **and** `build/stremio_voice.zip` (the same file under the old name) to every release, exactly as `build.sh` produces them; they are already signed. Keep attaching both: Voice Search 2.3 and earlier only look for the old name, and the app takes the new name first.

Maintainers: opening Help runs `ReportActivity`, which builds the log (`ReportBuilder.uploadBody`, with `Redactor`; the plain-Java parts are tested), uploads it with `LogUpload` (a POST to `https://dpaste.com/api/v2/`, `expiry_days=14`, `User-Agent: FireTV-VoiceSearch`, at most one request a second per dpaste's terms; the cap `LogUpload.UPLOAD_MAX` is well under the 1 MB a test paste was accepted at) and draws a QR code for `ReportSender.LOG_PAGE` plus the paste's id. That page is `docs/log/index.html`, served by GitHub Pages from `main` / `docs` at `metaljay.github.io/firetv-voice-search/log/`; it accepts letters and digits only after the `#` and only ever builds `https://dpaste.com/<id>`, and `test/log_page_test.sh` checks that (and, with node, runs the page's script against a fake page). If the upload fails, the screen falls back to a new-issue address with a trimmed log (`ReportBuilder.fallbackUrl`) for the repository in `ReportSender.REPORT_REPO`. `Redactor` and the saved log's script filters (`service.sh`) remove the same things, and `test/kb_script_test.sh` compares them. `check_no_tokens.sh` fails the build if a GitHub token-like string is in any tracked file.

## Licence and credits

MIT, see [LICENSE](../LICENSE). The microphone icon shape is from Google's Material Icons (Apache 2.0). The QR code on the problem-report screen is drawn by [Project Nayuki's QR Code generator library](https://www.nayuki.io/page/qr-code-generator-library) (Java, MIT licence), included unchanged in `app/src/io/nayuki/qrcodegen/` with its licence headers. Stremio, Nuvio, WuPlay, TiviMate, SmartTube, YouTube, Netflix, Alexa and Fire TV are trademarks of their owners.

## A note for Amazon and app makers

This is an unofficial hobby project, made to find shows by voice in the apps people already use. It isn't connected with or endorsed by Amazon or by any of the apps it opens. If you're from Amazon or one of those apps and you'd like something changed, or this project taken down, please [open an issue](https://github.com/metaljay/firetv-voice-search/issues) and I'll respond promptly and happily.
