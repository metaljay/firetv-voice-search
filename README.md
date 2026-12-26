<p align="center"><img src="docs/readme/hero.png" alt="Voice Search for Fire TV. Say it. Watch it. Hold the voice button, say a film, show or channel, and your favourite app opens right on it." width="880"></p>

<a href="https://buymeacoffee.com/metaljay"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me a Coffee" height="40"></a>

**Free.** Works with Stremio, Nuvio, WuPlay, TiviMate, SmartTube, Metrolist (music) and Amazon's own search. Needs a rooted Fire TV Stick: [is mine suitable?](#root-your-fire-tv)

## What you get

<table>
<tr>
<td width="33%" valign="top"><img src="docs/readme/listening.png" alt="The listening bar along the bottom of the TV while the voice button is held"><br><b>01 · Your app, straight away</b><br>Say “Bluey” and Stremio opens on its results for Bluey. No Alexa chat, no Amazon screen in between.</td>
<td width="33%" valign="top"><img src="docs/readme/pick-row.png" alt="Illustration: a row of matching titles to choose from"><br><b>02 · Pick from a row</b><br>For Nuvio and WuPlay, a row of matching titles appears. Choose one and it opens.</td>
<td width="33%" valign="top"><img src="docs/readme/continue.png" alt="Illustration: Continue Watching cards on the Fire TV home screen"><br><b>03 · Carry on watching</b><br>Up to six cards (three to start with) on the home screen for whatever you’re part-way through.</td>
</tr>
</table>

<img src="docs/settings.png" alt="The settings screen: a tile for each app, a Continue Watching switch and four buttons" width="440" align="right">

**One simple settings screen.** Pick your usual app with one press. Open it from the Voice Search tile, or just say “Voice settings”.

<br clear="right">

## Try saying

| You say | What happens |
|---|---|
| “Bluey” | Your usual app opens on Bluey |
| “Peppa Pig on SmartTube” | SmartTube searches, just this once |
| “Michael Jackson on Metrolist” | Metrolist searches for the music |
| “Sky News channel” | TiviMate lines up the live channel: press OK to watch |
| “The Crown on Netflix” | Amazon’s results open (Netflix can’t be searched directly) |
| “Alexa” | Your next press goes to Alexa |
| “Voice settings” | The settings screen opens |

## Install in three steps

1. **Get the app.** Find *Voice Search* in [Open Shelf](https://github.com/wingedpanther/openshelf) with install code **64984**, or download `VoiceSearch.apk` from the [latest release](https://github.com/metaljay/firetv-voice-search/releases/latest).
2. **Follow the screens.** It checks your stick, fetches the add-on and makes sure it’s genuine. With Magisk 31.1 or later, first allow *Voice Search* in Magisk’s **Superuser** tab (see below).
3. **Restart and talk.** Hold the voice button and say what you want to watch.

<img src="docs/readme/setup.png" alt="The Voice Search setup app on a Fire TV" width="560">

**What you need**

- A Fire TV Stick rooted with Magisk (see [Root your Fire TV](#root-your-fire-tv))
- Stremio, Nuvio, WuPlay, TiviMate, SmartTube or Metrolist, or none of them and just use Amazon’s search
- Built and tested on a Fire TV Stick 4K Max (2nd gen), Fire OS 8.1.8.5. People report it working on a 4K Plus and a Cube (3rd gen). [Details](docs/GUIDE.md#tested-on)

## Root your Fire TV

Voice Search only works on a rooted Fire TV with [Magisk](https://github.com/topjohnwu/Magisk). Without root it can't hear you (Alexa's speech-to-text is for system apps only), take over the voice button, send Netflix, iPlayer and others to Amazon's search, or hand the button back to Alexa if it stops.

- **Which sticks:** whether a stick can be rooted depends on the model and the Fire OS version it is on, and Amazon's updates can close a way in. Voice Search was built and tested on a Fire TV Stick 4K Max (2nd gen, `AFTKRT` / `karat`) on Fire OS 8.1.8.5 with Magisk 31.1. For what is known about that model, see XDA's thread [Fire TV Stick 4K Max 2nd Gen (karat) features and important info](https://xdaforums.com/t/fire-tv-stick-4k-max-2nd-gen-karat-features-and-important-info.4631995/), and look in XDA's Fire TV forums for the newest rooting guide for your own model and Fire OS version. Guides move and go out of date, so this page doesn't copy their steps.
- **Allow Voice Search in Magisk:** Magisk 31.1 and later has no permission prompt, so an app must be allowed ahead of time. Open Magisk, go to **Superuser**, press **+** (top left) and switch on **Voice Search**. Until then Magisk refuses it at once. Older Magisk asks on screen instead.
- **Magisk:** download it only from its official page, <https://github.com/topjohnwu/Magisk>.
- **Rooting can brick a stick.** Do it at your own risk, read the whole guide for your exact model and Fire OS version first, and know the way back before you start.

## Good to know

- **Alexa steps aside.** While Voice Search is on, the voice button is its own. Say “Alexa” on its own to hand the next press back.
- **Voice typing in keyboards:** an optional switch leaves the button with Fire TV while its keyboard is open, where Amazon offers voice typing. [Details](docs/GUIDE.md#voice-typing-in-keyboards)
- **It keeps itself up to date,** but only installs when you choose Install, and you can go back a version. [Updates](docs/GUIDE.md#updates)
- **Easy to remove:** one Remove button on the settings screen. [Removing](docs/GUIDE.md#removing)
- **Your viewing history isn’t uploaded.** Some lookups (film details, card pictures) go to public catalogues. [Privacy in full](docs/GUIDE.md#privacy-what-it-reads-writes-and-sends)

> [!NOTE]
> **Unofficial and experimental.** Not affiliated with or endorsed by Stremio, Nuvio, WuPlay, TiviMate or Amazon. It installs a system app through Magisk and has been tested on one device. Use it at your own risk.

## Want the details?

- [Every feature, explained](docs/GUIDE.md#every-feature-explained)
- [Privacy: what it reads, writes and sends](docs/GUIDE.md#privacy-what-it-reads-writes-and-sends)
- [Before you install: the risks and the way back](docs/GUIDE.md#before-you-install)
- [Updates](docs/GUIDE.md#updates) and [removing it](docs/GUIDE.md#removing)
- [Something not working? Report a problem](docs/GUIDE.md#reporting-a-problem)
- [How it works, and building it yourself](docs/GUIDE.md#how-it-works)

## ☕ Support

This is made and looked after in spare time. If it's useful to you, you can [buy me a coffee](https://buymeacoffee.com/metaljay). Thank you!

<a href="https://buymeacoffee.com/metaljay"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me a Coffee" height="40"></a>

---

<sub>Formerly “Stremio Voice” (existing installs update in place). MIT licence: see [LICENSE](LICENSE) and [credits](docs/GUIDE.md#licence-and-credits). [A note for Amazon and app makers](docs/GUIDE.md#a-note-for-amazon-and-app-makers).</sub>
