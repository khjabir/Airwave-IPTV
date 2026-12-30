<p align="center">
  <img src="docs/icon.png" width="128" alt="Airwave IPTV logo">
</p>

<h1 align="center">Airwave IPTV</h1>

<p align="center">
  Live TV for Android phones, Android TV and the web, built on the public
  <a href="https://iptv-org.github.io/">iptv-org</a> channel list.<br>
  One Android app for phone and TV, and a web app that needs no install.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0 or newer">
  <img src="https://img.shields.io/badge/Android%20TV-ready-0E4A4F" alt="Android TV ready">
  <img src="https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Web-installable%20PWA-E2553F" alt="Installable web app">
  <img src="https://img.shields.io/badge/License-MIT-E8BC5E" alt="MIT licence">
</p>

<p align="center">
  <img src="docs/showcase.png" alt="Airwave IPTV on a television and a phone">
</p>

## Contents

- [What it does](#what-it-does)
- [Screenshots](#screenshots)
- [Install](#install)
- [Web app and website](#web-app-and-website)
- [Using it](#using-it)
- [How it works](#how-it-works)
- [Make it yours](#make-it-yours)
- [Build from source](#build-from-source)
- [Tests](#tests)
- [Project layout](#project-layout)
- [Status and roadmap](#status-and-roadmap)
- [Contributing](#contributing)
- [Disclaimer](#disclaimer)
- [Acknowledgements](#acknowledgements)
- [Licence](#licence)

## What it does

- **Every channel in the iptv-org list**, about 13,000 at the time of writing, organised by
  category, language and country, with search.
- **Your language and country first.** Home opens on one language, then one country, then the
  world. The first start asks which, with India and Malayalam filled in: one press on "Start
  watching" and you are in. Settings changes both later. Movies, music and entertainment lead every
  list.
- **Three looks, chosen in Settings.** Pure black, the default: flat and true black, at home on
  OLED screens and easy on older TVs. Glass: see-through panels over soft light that takes its
  colour from the channel you are on. Backwater: the original teal evening. Screens, the highlight
  and the lists move smoothly, and "Animations" turns that down to the essentials.
- **Opens on its own mark.** The logo is a play arrow with one wave through it; while the channels
  load, the wave travels. The splash goes the moment there is something to show.
- **Every logo on a dark tile.** No white boxes in a dark room. A logo drawn in black has its
  lettering turned light, one drawn on white paper loses the paper, and colours stay as the
  channel chose them.
- **Hide what you don't watch.** Whole categories in Settings, a single channel from the player.
  The adult category can be put behind a PIN.
  A channel that failed to play on your device is drawn faint for three days, or left out if you
  prefer.
- **Follows the list by itself.** When iptv-org adds, repairs or removes a link, the app picks it
  up within hours. No rebuild, no manual playlist import.
- **Looks for a newer link before giving up.** When none of a channel's links plays, the latest
  list is fetched there and then, and a link that was not tried yet plays by itself.
- **Shows what is on, before you press anything.** The programme on now stands under each channel,
  and the Guide page is a full TV guide: channels against the clock, for the next 24 hours. On a TV
  the arrows walk through it; OK plays what is on, or sets a reminder for what comes later. The
  listings come from public programme guides, which know the better-known channels: about one
  channel in ten, most of the main Malayalam ones among them. A channel no guide knows simply
  shows nothing. See [Programme guide](#programme-guide).
- **Tries channels before you do.** On Wi-Fi, while the menus are in front, the channels you are
  likely to pick are asked from your own connection, and any that don't answer are drawn faint.
- **Your own playlists.** Add the link of any M3U playlist and its channels get a row, groups and
  search of their own, next to the public list.
- **Set up once.** Favourites, playlists and the rest go from the phone to the TV over your home
  Wi-Fi, with four digits instead of an account. A playlist's link can be sent from any phone's
  browser, which beats typing it with a remote.
- **In Malayalam too.** The menus follow the device's language, or the one chosen in Settings. A
  new language is one file: see [Add a language](#add-a-language).
- **Picks the best link.** Channels often have several stream addresses. The app checks them just
  before playing, starts with the sharpest one that answers, and falls back to the next if it stops.
- **A real TV interface.** Side menu, rows that remember where you were, a letter grid for search
  that never hides the results, and channel zapping with Up and Down.
- **A full set of player controls.** Swipe for volume, brightness and the next channel on a phone;
  number keys, last channel and a sleep timer on a TV; pause, picture size, quality, sound language
  and subtitles.
- **Keeps playing when you leave.** On a phone a channel can carry on in a small window, or as
  sound only with its controls in the notification and on the lock screen, and it can be cast to
  a Chromecast. It also works in split screen.
- **At home on a TV.** Your favourites as a row on the Android TV home screen, and channel names
  by voice where the remote has a microphone.
- **Tells you when there is a new version**, and installs it when you agree. An app installed
  from a file gets no updates from a store.
- **Favourites and recently watched**, kept on the device. Favourites can be put in your own
  order, and the recently watched list can be cleared.
- **Your own additions.** One small file adds a stream, a "Watch on YouTube" button or a channel of
  your own, or hides a channel.
- **In the browser too.** The same app runs as a web app with nothing to install, and the
  project deploys as a website with a download page for the Android build.
- **No account, no ads, no tracking.** The app talks to iptv-org, to the logo hosts, to the
  stream you are watching, to the public programme guides, and to GitHub once a day to look for a
  new version. The one exception is casting: see [How it works](#how-it-works).

## Screenshots

**Television**

| Home | Guide |
|---|---|
| ![Home on a TV](docs/screenshots/tv-home.png) | ![The TV guide](docs/screenshots/tv-guide.png) |

| Browse | Search |
|---|---|
| ![Browse on a TV](docs/screenshots/tv-browse.png) | ![Search on a TV](docs/screenshots/tv-search.png) |

**Phone**

<p>
  <img src="docs/screenshots/phone-home.png" width="230" alt="Home on a phone">
  <img src="docs/screenshots/phone-guide.png" width="230" alt="The guide on a phone">
  <img src="docs/screenshots/phone-browse.png" width="230" alt="Browse by language on a phone">
  <img src="docs/screenshots/phone-search.png" width="230" alt="Search on a phone">
</p>

Channel logos are loaded from the list while the app runs; most are left out of these pictures.

## Install

Download the latest `AirwaveIPTV-x.y.apk` from the project's website (the Download button always
points at the newest build) or from the [Releases page](../../releases/latest), or
[build it yourself](#build-from-source). The same file installs on phones and on TVs.
It needs Android 7.0 or newer.

**Phone or tablet**

Open the APK from the Files app and allow the install when asked.

**Android TV**

Pick whichever is easiest:

- **USB stick:** copy the APK to a stick, plug it into the TV, and open it with a file manager
  from the TV's Play Store. The TV asks once to allow installs from that file manager.
- **Over Wi-Fi:** install "Send Files to TV" on both the phone and the TV, send the APK across, and
  open it on the TV.
- **From a computer:** turn on Developer options and network debugging on the TV, then

  ```
  adb connect <tv-ip-address>
  adb install -r AirwaveIPTV-x.y.apk
  ```

The app appears on the TV home screen with its own banner.

## Web app and website

The `web/` folder holds two things that deploy together as one static site:

| Address | What it is |
| --- | --- |
| `/` | The website: what Airwave is, screenshots, **Open the TV** and **Download for Android** |
| `/tv/` | The web app: the same Home, Browse, Favourites, Search and player, in the browser |
| `/download/` | The newest APK and a small `latest.json` describing it |

The web app is a progressive web app: it can be added to a phone's home screen or installed from
Chrome or Edge, opens full screen, keeps its own files on the device, and shows the last saved
channel list when there is no connection. It works with a mouse, a finger, or the arrow keys and
Enter, so it is usable on a TV browser too. It reads the same three iptv-org files as the Android
app and sorts them with the same rules (`web/tv/catalog.js` is a port of `CatalogBuilder.kt`, and
both are checked against the same sample list).

### Deploy on Vercel

[![Deploy with Vercel](https://vercel.com/button)](https://vercel.com/new/clone?repository-url=https%3A%2F%2Fgithub.com%2Fkhjabir%2FAirwave-IPTV)

Import the repository in Vercel and press Deploy. There is nothing to configure: `vercel.json`
tells Vercel to run `node scripts/build-web.mjs` and serve the `public/` folder it produces.
There are no dependencies to install and no environment variables.

If you fork the project, change the one line in `web/assets/config.js` that names the GitHub
repository, so the links, the download button and the nightly stream check point at your fork,
and the `repo` line in `app/src/main/res/values/strings.xml` so the app looks for its updates there.

The nightly stream check runs on GitHub, not on Vercel, and is off until you switch it on. GitHub
runs only what lies in `.github/workflows`, so copy it there, commit and push:

```
mkdir -p .github/workflows && cp scripts/workflows/stream-check.yml .github/workflows/
```

Then allow it to save its result: on GitHub, Settings, Actions, General, "Workflow permissions",
"Read and write permissions". Run it once by hand from the Actions tab to get the first result. The web app works the same without it; it just can't warn about dead channels ahead
of time.

### Publishing a new Android build

Raise `versionCode` and `versionName` in `app/build.gradle.kts`, then:

```
scripts/release.sh                                                   # builds, signs and checks AirwaveIPTV-2.1.apk
gh release create v2.1 AirwaveIPTV-2.1.apk --title "Airwave IPTV 2.1"  # or attach the file on GitHub's Releases page
```

The **Download for Android** button finds the newest build by itself. Either of these works:

- **GitHub release (recommended).** A release tagged like `v2.1` with the APK attached. The website
  asks GitHub for the latest release when the page opens, so the button changes without a new
  deploy, and the repository stays small.
- **A file in the repository.** Put `AirwaveIPTV-2.1.apk` in the project folder and push. The
  build copies the highest-numbered `AirwaveIPTV-*.apk` into the site, along with its size and
  SHA-256 checksum. Keep only the newest one: git remembers every file ever pushed.

When both exist, the higher version wins. With neither, the button leads to the Releases page.

The installed app looks in the same two places once a day and offers the newer build to people
who already have it. Android installs it only when it is signed with the key it knows: see
[Signing](#signing).

### Run it locally

```
node scripts/build-web.mjs     # assembles public/
node scripts/serve-web.mjs     # serves it at http://localhost:4173
```

### What a browser can and cannot play

Browsers are stricter than an app, and the web app says so where it matters:

- A page served over https may not play plain-http streams, and browsers do not play DASH by
  themselves. Channels with only such links are left out of the web app: about 16 in 100 of the
  full list at the time of writing, far fewer among Indian channels. Settings shows the exact number.
- Some broadcasters' servers do not let web pages read their streams. The web app then hands the
  stream to the browser's own player where there is one (Safari, Chrome on Android, recent desktop
  Chrome); elsewhere it says the channel cannot be played in a browser.
- A web page cannot send the custom headers a few streams ask for.

The Android app has none of these limits, which is why the website offers both.

## Using it

| | Phone | TV remote | Browser |
|---|---|---|---|
| Play a channel | Tap | OK | Click, or Enter |
| Add or remove a favourite | Touch and hold | Hold OK | Right-click, or hold Enter |
| Step back | Back | Back | Esc |

Home shows rows; the last card of a long row opens the full list. Browse lists every category,
language and country. In the browser, `?` lists every key.

### The first start

A new install, or a first visit in a browser, opens on one short step: the country and the language
that come first on Home. India and Malayalam are filled in and "Start watching" has the highlight, so
one press or tap is enough. To change either, open it: the likely ones come first (where the device
says it is, and what that country's channels speak), then all from A to Z. On a phone or in a browser
you can type instead, short names such as "UAE" included. The channels load while you choose.

Nobody who updates, or who has used the web app before, is asked. A shared channel link opens the
channel first.

### Settings

| Setting | What it does |
|---|---|
| Look | Pure black, Glass or Backwater. Each is tried on as you choose it |
| Animations | On, or fewer: screens and the highlight then change at once. The device's own "remove animations" setting is respected either way |
| Menu language | English, Malayalam, or whichever the device uses |
| Language on top, Country | What Home opens on. Either can be "None" |
| Open on the last channel | Starts playing what was watched last instead of opening on Home |
| Add a playlist | The link of an M3U playlist of your own. Each one added has a line here to read it again or remove it |
| Copy to another device, Copy from another device | Moves favourites, playlists, hidden channels, look and language. See [Copying your setup](#copying-your-setup) |
| Show what's on | The programme guide: under the channels, on the Guide page and in the player. Off, no guide is downloaded or asked |
| Reminders | The ones that are set. Pressing one takes it back |
| Try channels in the background | On Wi-Fi, asks the likeliest channels whether they answer. "Try them now" does it on any network and shows the count |
| Categories | Hides whole categories from every list, the Adult category included |
| Hidden channels | Brings back channels you hid from the player's Options |
| Hide them instead | Leaves out channels that didn't play, instead of drawing them faint. Favourites always stay |
| Forget them | Clears the memory of what didn't play |
| PIN for the adult category | Four digits, asked for before the category opens and before it can be brought back from hiding |
| Clear the list | Empties "Watch again" |
| When you leave (phones) | Small window, keep the sound, or stop: what happens on Home or when the screen goes off |
| Check for changes now | Asks iptv-org for the list again, without waiting for the next check |
| Version (Android) | Shows the installed version and looks for a newer one |

Favourites has "Change the order": pick a channel up, move it, put it down.

### Adult channels

Channels that iptv-org marks as adult are listed in one place only: the last category in Browse,
"Adult (18+)". Opening it shows a warning first, once each time the app is started. These channels
never appear on Home, in All channels, in search, in language or country lists, in Favourites, in
Watch again, on the TV home screen or in voice results. Hiding the category in Settings removes it
altogether.

With a PIN set, the category opens only with its four digits, asks for them again each time it is
left, and needs them to come back from hiding. After five wrong tries there is a wait, and a longer
one after each further try. The PIN keeps children out; it is not a safe. Whoever can clear the
app's data in Android's settings (or the site's data in a browser) removes it, and the favourites
with it.

Groups in your own playlists whose names say so ("XXX", "18+", "Adults") go to this category too.

The iptv-org playlist itself carries very few such channels, so the category is small. Channels
added through `extra_channels.json` with the category `XXX`, or listed under `"adult"` there, are
treated the same way.

### Copying your setup

On the TV, open Settings, **Copy from another device**: it shows an address, a QR code and four
digits. Then either

- on a phone with the Airwave app, open Settings, **Copy to another device**, pick the TV and type
  the digits: favourites, playlists, hidden channels, the look and the language come over, or
- on any phone, point the camera at the code (or open the address in a browser) and paste a
  playlist's link, or a setup copied from the web app.

It goes straight from one device to the other over your home network. The TV listens only while that
page is open and only to someone who knows the digits, which change after five wrong tries. The
connection is plain http, as home devices have no certificates, so do this on a network you trust.
What you already have on the receiving device is kept. The PIN and what you watched are never sent.
Between two browsers, Settings in the web app makes a link that carries the setup; the part with your
choices stays in the browser and is sent to no server.

### While watching

| | Phone | TV remote | Browser |
|---|---|---|---|
| Channel list and buttons | Tap the picture | OK | Click or tap the picture, or Enter |
| Change channel | Swipe left or right, or the arrows beside Pause | Up / Down, CH+ / CH- | Up / Down, or swipe on a touch screen |
| Jump to a channel by number | | Number keys | Number keys |
| What is on now, next and later | Options, "Programme guide" | Guide button, or Options | Options, "Programme guide" |
| Go back to the last channel | Options | Last channel button, or the remote's Last key | Options |
| Pause and play | Button in the middle | Play/Pause key, or the Pause button | Space or K |
| Volume | Swipe up or down on the right half | The TV's own volume keys | + and -, the slider, or swipe on the right half |
| Brightness | Swipe up or down on the left half | | Swipe on the left half (dims the picture) |
| Sound off | Speaker button | The TV's own Mute key | M, or the speaker button |
| Picture size: fit, fill, stretch | Picture button, or Options | Options, or the remote's Zoom key | Options |
| Picture quality | Options | Options | Options |
| Sound language, subtitles | Options | Options, or the Subtitles and Audio keys | Options |
| Sleep timer | Options | Options, or Menu | Options |
| Keep watching in a small window | Small-window button, or just press Home | | P, or Options |
| Listen with the screen off or in another app | Options, "Listen in the background"; or set "When you leave" to keep the sound | | The browser's own media controls |
| Cast to a Chromecast, or a TV with Chromecast built in | Options, "Cast to a TV" | | |
| Hide the channel from every list | Options | Options | Options |
| Lock the screen against touches | Lock button | | |
| Full screen | | | F |
| Watch the broadcaster's YouTube stream, where there is one | YouTube button | Watch on YouTube | YouTube button |

Background sound shows the channel in the notification shade and on the lock screen, with pause
and next and previous channel; headset buttons work too. The picture is switched off meanwhile.
Casting needs Google Play services on the phone, and the TV fetches the stream itself: channels
that only play with the app's own request headers, or that refuse web players, won't start there.
In split screen the player keeps playing while you use the other app.

Pausing live TV freezes the picture; playing again picks up live, not where it stopped. Quality,
sound language and subtitles appear in Options only when the stream offers a choice. Channel
numbers are a channel's place in the list being watched, the same "12 of 58" shown beside its name.
Brightness set by swiping applies only to the player and goes back to normal on leaving it. In a
browser, a page cannot reach the screen's backlight, so the swipe darkens the picture instead, and
on iPhones the volume stays with the hardware buttons.

## How it works

```mermaid
flowchart LR
    A["iptv-org<br>index.m3u"] --> C["Catalogue"]
    B["index.language.m3u<br>streams.json"] -. optional .-> C
    E["extra_channels.json<br>(your additions)"] --> C
    C --> S["Home, Browse, Search"]
    S --> L["Link check<br>sharpest working link first"]
    L --> P["Player"]
```

The app downloads three files published by iptv-org and builds its catalogue from them:

| File | Used for |
|---|---|
| `iptv/index.m3u` | Every channel: name, logo, category, stream address |
| `iptv/index.language.m3u` | Which language each channel is in |
| `api/streams.json` | Backup stream addresses for the same channel |

It checks when the app opens and again whenever it comes to the front, at most every six hours.
The server answers "unchanged" when nothing was edited, so a check costs almost nothing. A copy is
kept on the device, so the app opens instantly and still works if a check fails.

Only the first file is required. If the other two are missing or change shape, the app carries on
without languages or backups instead of breaking.

Before a channel plays, its stream addresses are all checked at once. The sharpest one that
answers goes first and dead ones go to the back. Playback starts as soon as an HD link has
answered, without waiting for slow ones. If the playing link stops, the next is tried before any
error is shown.

When every link the app knows has failed, it asks iptv-org for the list once more before saying
so, unless it asked in the last ten minutes. The list on a device can be up to six hours old, and
links are repaired upstream every day. If the channel now has a link that was not tried, that
plays without anything being pressed, and the newer list is used from then on. If it has none,
the message says the list was checked. A channel the list gives no id is found again by its name
and country.

Nothing in the list is left out. Channels that appear only in `streams.json` are listed too.

### Programme guide

iptv-org lists channels, not programmes: it stopped publishing ready-made guides in 2023, and no
one publishes a free guide for every channel. So the app reads the few public guides there are,
and is strict about what it shows: a programme appears only when a guide really covers the present
moment. A guide that has fallen a day behind shows nothing rather than yesterday's programmes.

| Guide | Channels | How a channel is found in it |
|---|---|---|
| [Broadcast Atlas](https://broadcastatlas.com/developers/apps) | about 720, from many countries | by the same id iptv-org gives the channel |
| [TechieSneh's guide](https://github.com/mitthu786/tvepg) | Indian channels | by name, since its ids are its own |
| [epg.kanya.io](https://epg.kanya.io/us/guide.xml.gz), listed in iptv-org's own guide project | United States (Android only) | by id |
| Your own, if you set one | whatever it holds | by id, then by name |

For each channel the guides for its country are tried in order (yours first, then the country's,
then Broadcast Atlas) until one knows what is on. Names are compared without case, punctuation or
"(1080p)", and "HD", "SD" and "TV" are ignored when nothing matches as written, so "Asianet Movies"
finds "Asianet Movies HD". A name match is only made inside the guide's own country.

- **Android** reads the guides for the home country and Broadcast Atlas when the app is open on
  Wi-Fi (one to three megabytes), keeps what it read on the device, and asks again after three
  hours; an unchanged file is not downloaded twice. On mobile data it uses what it has until you
  open the Guide page. The American guide is fetched only for American channels. Which channels you
  watch never leaves the device.
- **The web app** reads the India guide the same way, in a worker so the picture never waits for
  it, and fills the cards and the Guide page from it. Broadcast Atlas does not let web pages read
  its file, so for other channels the page asks its schedule service about the one channel you opened, once, a moment after you settle on it. That tells
  Broadcast Atlas which channel was opened; the Android app tells nobody.
- Channels you only flick past are never asked about.

What to expect, measured on 25 December 2026 against the full list: 1,424 of 13,233 channels had
a programme on at that moment on Android (305 of 829 Indian ones, 744 American), and 21 Malayalam
channels, among them Asianet, Asianet News, Manorama News, Mazhavil Manorama, Mathrubhumi News,
24 News, Kairali, Media One and Sun Surya. Small cable channels are in no guide. These guides are
run by volunteers, and any of them can stop without notice. The India guide holds one day at a
time, so it runs dry at midnight in India until its next update: a minute past midnight the same
count was 1,172 channels, with 52 Indian and 2 Malayalam ones (those Broadcast Atlas also knows).
When no guide has a channel, the app shows its name as it always did.

**Reminders** ring a minute before the programme starts. On an Android phone that is a notification,
with the app open or closed. Most TVs don't show notifications, so there the reminder is a strip
across the app and works while Airwave is open; OK switches over. In a browser it works while the
page is open.

To depend on none of them, make your own guide with
[iptv-org/epg](https://github.com/iptv-org/epg) (it reads the public listings of Tata Play, Airtel,
Dish TV and some two hundred other sources into one XMLTV file), put the file where the app can
fetch it, and give its address in `guide_url` (`app/src/main/res/values/strings.xml`) and
`GUIDE_URL` (`web/assets/config.js`). A web page can only read it from a host that allows that;
GitHub's raw files do.

### Trying channels early

Whether a link works depends on where you are: some answer only in their own country, some not on
every network. No list can know that, so the app finds out from your own connection. While the
menus are in front and the network is not metered, it asks the channels you are likeliest to pick
(favourites, what you watched lately, the first dozen of each Home row; at most 220) for their
playlists, a few kilobytes each and never video, six at a time, and stops the moment something
plays. A channel whose every link refuses is drawn faint for a day; one that answers again is not
asked for six hours. A slow answer counts for nothing either way, and when nothing answers at all
the app takes it that the network is down and marks nobody. The broadcasters' servers see these
requests as they would see you opening the channel; "Try channels in the background" switches it off.
Adult channels are never asked.

Four more things reach outside the device, all optional:

- **New versions (Android).** Once a day the app reads the top folder of this repository on GitHub
  and its latest release, looking for an `AirwaveIPTV-x.y.apk` newer than the one installed. If
  there is one, it offers to download it and hands it to Android's installer, which asks again
  before installing and refuses a file signed with a different key.
- **Your own playlists.** Each is fetched from the address you gave, when you add it and every few
  hours after that.
- **Nightly stream check (web).** A scheduled GitHub Action,
  [`stream-check.yml`](scripts/workflows/stream-check.yml), once you have switched it on (see
  [Deploy on Vercel](#deploy-on-vercel)), asks each channel whether it answers
  and whether it lets web pages play it, and publishes the answer as `health.json` on a branch of
  its own, `stream-health`. The web app reads it and draws those channels faint before anyone taps
  them. A channel is reported only after failing two nights running, and "not from here" answers
  are never held against it.
- **Casting (Android phones).** Uses Google's Cast library, the only part of the app that talks
  to Google Play services. Nothing in it runs until "Cast to a TV" is opened; while it is in use,
  the library reports its own usage to Google, as it does in every app that casts. To build the
  app without it, and without the menu entry: `./gradlew assembleRelease -Pairwave.cast=false`.

On Android TV, favourites are also written to the TV's own home-screen database as a row of cards
(`airwave://watch/<channel id>` opens one). Whether the row is shown is up to the TV: classic
Android TV shows it, the newer Google TV home mostly ignores rows from apps.

### Looks, movement and speed

The looks are sets of colours and surfaces: `Tones` in `ui/Theme.kt`, and the `data-look` blocks at
the top of `web/tv/app.css`. Every screen asks the theme for its colours, so a new look is one more
set.

The Glass look is built to cost the same as a flat one:

- Nothing is blurred while you watch it. The panels are see-through over light that is already
  soft, which looks like frosted glass without the per-frame blur that slows a TV down. The one
  exception is in the browser, where the rows of Home pass under a frosted strip. TVs, two-core
  devices and devices set to reduce transparency never get it, and any other device loses it by
  itself if its frames come slowly the first few times Home scrolls.
- The light behind the page is two gradients. It is redrawn only while it changes colour, and not
  at all while the highlight is travelling.
- What moves is a scale, a slide or a fade of something already drawn. The highlight is drawn
  around a card that keeps its size, so nothing is laid out again when it arrives or leaves.
- On a device Android calls low on memory, a first start has fewer animations.

### The splash

The splash covers real waiting and adds none of its own: there is no minimum time, except on the very
first start, where it stays for about a second before the welcome. When the
channels are ready, Home is built under it with the remote already on the first card, and the
splash dissolves over it without taking a press or a touch. If the wait passes a second and a half
it says what it is waiting for, and if the list cannot be fetched it makes way for the message.
With fewer animations the mark stands still and the splash goes at once.

- **Android** shows a launch window before an app has started. `res/drawable/splash_mark.xml` puts
  the mark there, and `ui/Splash.kt` takes over with the same mark, same size, same place, now
  moving; `SplashTest` compares the two pictures. On Android 12 and later the launch window also
  takes the colour of the look you chose, from the second start on.
- **The web app** has it in the page itself, so it is there from the first paint. The wave is a line
  in the page's own colour sliding over the arrow, which the graphics chip does alone: it keeps
  moving while the page is busy reading 13,000 channels.

### Logos on dark tiles

Channel logos come in every shape: dark marks on nothing, white marks on nothing, artwork on white
paper, pictures with a ground of their own. A tile is dark in every look, so each logo is looked at
once and made to fit (`ui/LogoDress.kt`, and the same rules in `web/tv/logo.js`):

| The logo | What happens |
|---|---|
| Shows well already | Left alone |
| Has dark lettering that would vanish | The dark parts turn light. Colours stay; a dark colour is brightened. Black lettering on a bright badge stays black |
| Is drawn on white paper | The paper is taken away, and what was dark on it turns light |
| Has a dark ground of its own | The tile takes that colour, so the artwork runs to its edge |
| Is a picture, or has a bright ground | Shown whole, as a small card on the dark tile |

None of this is done where it could hold up a key press. On Android a logo is redrawn as it is
loaded, off the main thread, and Coil keeps the result. In the browser a worker does it
(`web/tv/logo-worker.js`), and what was found is remembered between visits, so most logos are
simply shown the next time.

The browser has one limit the app does not. A page may only read a picture's pixels if the host
allows it. The hosts behind about nine logos in ten do; a logo from any other host is shown as it
comes, with a thin rim of light so that a dark one can still be seen.

In the browser the same pass made the lists quicker than before in every look: rows far from view
are no longer drawn, logos are fetched a row at a time instead of being watched one by one, long
grids are stepped through by row and column instead of measuring every card, and scrolling to the
highlight is a short glide of the scroll position instead of the browser's own smooth scrolling.

## Make it yours

### Add links, a YouTube button, or your own channels

`app/src/main/assets/extra_channels.json` is laid over the iptv-org list:

```json
{
  "channels": [
    { "id": "ReporterTV.in", "youtube": "https://www.youtube.com/channel/UCFx1nseXKTc1Culiu3neeSQ/live" },
    { "id": "MediaOne.in", "streams": ["https://example.com/official/hd.m3u8"] },
    { "name": "My channel", "country": "IN", "languages": ["Malayalam"], "categories": ["News"],
      "streams": [{ "url": "https://example.com/live.m3u8", "referrer": "https://example.com/" }] }
  ],
  "hidden": ["SomeChannel.in"],
  "adult": ["SomeLateNightChannel.us"]
}
```

| Field | Meaning |
|---|---|
| `id` | The channel's iptv-org id, with or without the `@feed` part. Find it by searching the channel on [iptv-org.github.io](https://iptv-org.github.io/). Leave it out to add a new channel. |
| `streams` | Stream addresses, tried along with the list's own. A stream can be a plain address or an object with `url`, `userAgent` and `referrer`. |
| `youtube` | The broadcaster's own live stream on YouTube. Adds a button that opens it in the YouTube app. |
| `name`, `logo`, `country`, `categories`, `languages` | Describe a new channel, or override what the list says. |
| `hidden` | Ids of channels to leave out of the app. |
| `adult` | Ids of channels to move into the Adult (18+) category, whatever the list says about them. The file ships with the ids iptv-org's own database flags. |

Only add streams that a broadcaster serves openly. YouTube streams are opened in the YouTube app
because YouTube allows playback only in its own player.

To change these without rebuilding, host the file somewhere public and put its raw address in
`EXTRAS_URL` in `data/Repo.kt`. The app then follows it the same way it follows the iptv-org lists.

### Add a language

The menus are written in English and translated by one file per language, shared by the Android app
and the web app: `web/tv/lang/ml.json` for Malayalam. It lists each English sentence next to its
translation; `{0}` and `{1}` stand for numbers and names. To add a language, copy that file to
`web/tv/lang/<code>.json`, translate the right-hand side, and add the code and the language's own
name to `TONGUES` in `data/Words.kt` and `web/tv/words.js`. A sentence that is missing stays in
English, so it can be done bit by bit. Names of languages and countries come from the device.
Corrections to the Malayalam are welcome.

### Change the rest

| To change | Edit |
|---|---|
| The language and country a fresh install starts with | the defaults of `Taste` in `data/Models.kt` (and `DEFAULT_TASTE` in `web/tv/catalog.js`) |
| Which rows Home shows, and their order | `CatalogBuilder.organize()` in `data/CatalogBuilder.kt` |
| Channels pinned to the front of the Malayalam row | `MALAYALAM_FIRST` in the same file |
| Where new versions are looked for (forks: your own repository) | `repo` in `app/src/main/res/values/strings.xml`, and `REPO` in `web/assets/config.js` |
| Where the list is downloaded from | the URLs at the top of `data/Repo.kt` |
| How often it checks | `STALE_AFTER_MS` in `data/Repo.kt` |
| Your own programme guide, asked before the public ones | `guide_url` in `app/src/main/res/values/strings.xml`, and `GUIDE_URL` in `web/assets/config.js` |
| Which public programme guides are read | `FILES` in `data/Guide.kt`, and in `web/tv/guide.js` |
| App name | `app/src/main/res/values/strings.xml` |
| Colours and type, or a look of your own | `Tones` in `ui/Theme.kt`, and the `data-look` blocks at the top of `web/tv/app.css` |
| Logo, icon and TV banner | `docs/logo.svg` is the mark itself. The app's copies: PNGs under `app/src/main/res/mipmap-*` and `drawable-*`, `drawable/splash_mark.xml`, `drawable/ic_stat_airwave.xml`, and `Mark` in `ui/Splash.kt`, which draws it moving. The web's: `web/assets/icons/`, and the splash in `web/tv/index.html` |

A fresh install offers India and Malayalam, and every viewer can change that on the first start or
in Settings. The countries and languages offered there are in `web/tv/shared/places.json`, which
`node scripts/make-places.mjs` makes again from the current channel list. Change the defaults above and your own build starts Tamil-first or Hindi-first; change
`organize()` and it becomes a sports-first app.

## Build from source

You need JDK 17 or newer and the Android SDK. Android Studio installs both and offers to download
SDK Platform 37.2 the first time.

```
git clone https://github.com/khjabir/Airwave-IPTV.git
cd Airwave-IPTV
./gradlew assembleRelease
```

Or open the folder in Android Studio and press Run.

The APK is written to `app/build/outputs/apk/release/app-release.apk`.

### Signing

Android installs an update over an existing app only when it is signed with a key it accepts, so use
one key for every release you hand out.

1. Create a key once, in the `signing` folder, which git ignores:

   ```
   mkdir -p signing
   keytool -genkeypair -keystore signing/my.keystore -alias airwave -keyalg RSA -keysize 4096 -validity 18250
   ```

2. Copy `docs/signing.properties.example` to `signing/signing.properties` and fill in the key's details.
3. Keep a copy of the `signing` folder somewhere safe. Without it no update can be made for an app
   that people have already installed.

`scripts/release.sh` builds the APK, signs it, checks it and puts it in the project folder. Without a
`signing` folder the build still works and signs with the debug key, which is fine for trying the app
but not for releases.

**The key changed in version 2.0.** Up to 1.9 this project's builds were signed with a key that had
been published in this repository by mistake, so anyone could have made a file that Android took for an
update of Airwave. Since 2.0 there is a new key, and the APK carries a note signed by the old one that
says the new one takes over. Android 9 and later read that note: 2.0.1 installs over any 1.x like an
ordinary update, nothing is lost, and from then on a file signed with the old key alone is refused.
Android 7 and 8 do not know such notes and go on accepting the old key, so on those install only files
from this page.

2.0 itself could not be installed over 1.x on Android 9 and later (`INSTALL_FAILED_DUPLICATE_PERMISSION`):
its note left out the right to take over the app's own permission. 2.0.1 has it, and `scripts/release.sh`
now stops when the note lacks it.

The new key's certificate has the SHA-256 fingerprint

```
1c8373472c5c44a77bbc7b6e1d9db91739862f60c4990280bd603e64824c3ba2
```

## Tests

```
./gradlew testDebugUnitTest
```

This needs no device. It covers the catalogue logic against a small sample list, and renders the
real screens off-screen and drives them with remote keys: initial focus, moving between rows, the
side menu, search, Back, favourites, the player's channel list. Pictures of each screen land in
`app/build/outputs/screens`.

Two optional switches use live data:

```
./gradlew testDebugUnitTest -Piptv.data=/folder/with/the/three/downloaded/files
./gradlew testDebugUnitTest -Piptv.live=true     # downloads the real list and plays real streams
```

The live switch also asks the real programme guides about every channel and prints how many they
cover. The guide's rules live twice, in `data/Guide.kt` and `web/tv/guide.js`; both are held to the
same examples in `app/src/test/resources/fixture/guide.json`, so the two cannot drift apart.

The web app's rules (catalogue, guide, logos, playlists, PIN and the rest) and the nightly stream check have their own tests,
which need only Node:

```
node --test web/test/*.test.mjs
```

To try the stream check itself on a few channels:

```
node scripts/check-streams.mjs --limit 100 --out /tmp/health.json
```

## Project layout

```
app/src/main/
  assets/extra_channels.json     your additions on top of the list
  java/com/airwave/iptv/
    AirwaveApp.kt                start-up, logo loading
    MainActivity.kt              tabs: side menu on TV, bottom bar on phone
    GridActivity.kt              the full list behind "See all" and Browse, and the adult warning
    PlayQueue.kt                 the list the player zaps through
    Links.kt                     requests from outside: home-screen cards, spoken channel names, reminders
    TvHome.kt                    the Favourites row on the Android TV home screen
    data/
      Repo.kt                    downloads the lists and keeps them fresh
      Guide.kt                   the programme guide: reads the public guides, matches channels, says what is on now
      Reminders.kt               programme reminders: the alarm, the notification
      OwnLists.kt                playlists you add yourself
      Checker.kt                 tries the likeliest channels in the background
      Handover.kt                copying a setup from one device to another; Qr.kt draws the code
      Pin.kt                     the PIN in front of the adult category
      Words.kt                   the app's words in other languages
      Places.kt                  the countries and languages the first start offers
      M3uParser.kt               reads the playlists
      StreamsJson.kt             reads the backup-stream file
      CatalogBuilder.kt          merges them and decides what goes where
      CatalogCache.kt            the copy kept on the device
      Extras.kt                  reads extra_channels.json
      LinkProbe.kt               picks the sharpest working link before playing
      UserStore.kt               favourites, recently watched and everything chosen in Settings
      Updates.kt                 looks for a newer version and hands it to Android's installer
    ui/
      Theme.kt                   the three looks, the light behind the page, how things move, sizes
      Components.kt              cards, buttons, remote and touch handling
      Glyphs.kt                  the player's own icons
      Splash.kt                  the splash: the mark with its wave moving, until there are channels
      Welcome.kt                 the first start: which country and language come first
      Logo.kt                    the tile a logo sits on, and its initials when it has none
      LogoDress.kt               how a logo is made to fit a dark tile (the same rules as web/tv/logo.js)
      Screens.kt                 Home, Browse, Favourites, Search
      GuideScreen.kt             the TV guide: channels against the clock
      Settings.kt                Settings and its lists of choices
      HandoverPages.kt           adding a playlist, and sending or receiving a setup
      PinPad.kt                  choosing and asking for the PIN
      DueStrip.kt                a reminder whose moment has come
      Names.kt                   headings in the language in use
      UpdatePrompt.kt            the offer of a new version
      YouTube.kt                 hands a YouTube stream to the YouTube app
    player/
      PlayerSession.kt           playback, backup links, the look for a newer link, the guide's answer, remote keys, quality, sleep timer
      PlayerScreen.kt            what is drawn over the picture, and the phone's swipes
      PlayerActivity.kt          full-screen window, the small floating one, what happens on leaving
      PlaybackService.kt         background sound: notification and lock-screen controls
app/src/cast/                    Caster.kt: casting to a Chromecast, through Google's Cast library
app/src/nocast/                  what replaces it in a build made with -Pairwave.cast=false
app/src/test/                    tests and a small sample list
docs/                            images used in this file and on the website
web/
  index.html, site.css, site.js  the website
  assets/config.js               the GitHub repository the site links to
  assets/icons/                  icons for the site and the installed web app
  tv/
    index.html, app.css          the web app's page and styles
    app.js                       fetching the lists, screens, remote and keyboard focus
    catalog.js                   merges the lists and decides what goes where (as CatalogBuilder.kt)
    player.js                    playback, link choice, backup links, the look for a newer link, keys while watching
    logo.js, logo-worker.js      how a logo is made to fit a dark tile (as LogoDress.kt), done off the page's thread
    guide.js, guide-worker.js    the programme guide: reading guide files, matching channels, what is on now (as Guide.kt)
    guideview.js                 the TV guide page (as GuideScreen.kt)
    own.js, setup.js, pin.js,
    checker.js, remind.js        the same as OwnLists, Handover, Pin, Checker and Reminders above
    welcome.js                   the first visit (as Welcome.kt)
    words.js, lang/ml.json       the translations, shared with the Android app
    shared/places.json           countries and languages for the first start, shared with the Android app
    sw.js, manifest.webmanifest  what makes it installable and usable offline
    vendor/hls.min.js            hls.js, for browsers that do not play HLS themselves
  test/                          tests for catalog.js, logo.js and the stream check
scripts/
  build-web.mjs                  assembles public/ for Vercel
  serve-web.mjs                  a local server for public/
  check-streams.mjs              the nightly stream check
  workflows/stream-check.yml     runs it every night on GitHub, once copied to .github/workflows
  make-places.mjs                makes places.json again from the current channel list
  release.sh                     builds, signs and checks the APK to publish
signing/                         your keys. Not in the repository
vercel.json                      tells Vercel how to build and serve the site
```

Built with Kotlin, Jetpack Compose, [Media3 ExoPlayer](https://github.com/androidx/media) for
playback, [Coil](https://github.com/coil-kt/coil) for logos and
[OkHttp](https://github.com/square/okhttp) for downloads. Casting uses Google's Cast library,
which is not open source and needs Google Play services on the phone; the rest of the app runs
without them. There is no server and no database:
the catalogue is rebuilt from the published lists.

The website and web app are plain HTML, CSS and JavaScript modules with no framework and no
build tooling beyond the copy script. Playback uses [hls.js](https://github.com/video-dev/hls.js)
where the browser needs it. Fonts, screenshots and `extra_channels.json` are taken from the
Android project at build time, so there is one copy of each.

## Status and roadmap

The app is young. It runs on Android phones, and the TV interface is covered by the automated
tests above; reports from more TV models are welcome. Casting, the TV home-screen row, voice
requests through an assistant, reminders, copying a setup and the in-app update are written against Android's documented
behaviour and tested as far as that goes without the hardware: reports from real devices are
especially welcome there. The web app is newer still: it is tested
in Chrome, and reports from Safari, Firefox and TV browsers are welcome.

Not built yet, and good places to help:

- "Continue watching" on the Android TV home screen, next to the Favourites row.
- Casting to TVs that are not Chromecasts (DLNA).
- RTMP and RTSP streams (a handful of channels in the list use them).
- Menus in more languages (see [Add a language](#add-a-language)).
- Playlists that need more than a link: Xtream logins, and films and series with their own pages.

## Contributing

Issues and pull requests are welcome.

- **A channel is missing, dead, or has the wrong name or logo:** that comes from the list, so
  please report it to [iptv-org](https://github.com/iptv-org/iptv). Fixes there reach every app
  that uses the list, including this one, without a new release.
- **The app misbehaves:** open an issue here with the device model, Android version, the channel
  you were on and what you saw.
- **Code changes:** keep one APK working on both phones and TVs, run
  `./gradlew testDebugUnitTest` before opening a pull request, and add a test when you change how
  the remote moves around a screen.

## Disclaimer

Airwave IPTV is a player. It contains no channels and hosts no video. Every stream address comes
from the public, community-maintained iptv-org list or from addresses you add yourself, and video
is fetched directly from the broadcaster's or its provider's servers.

The project is not affiliated with iptv-org or with any broadcaster. Channel names and logos
belong to their owners. Streams can be offline, or limited to particular countries, at any time.
Programme listings are fetched from the public guides named above, which are not ours and can be
wrong, late or missing.
You are responsible for making sure that watching a stream is permitted where you live. If you own
a stream and want it removed, iptv-org handles removal requests for its list.

## Acknowledgements

- [iptv-org](https://github.com/iptv-org) and its contributors, for the channel list.
- [Broadcast Atlas](https://broadcastatlas.com/), TechieSneh's
  [OTT EPG guide](https://github.com/mitthu786/tvepg) and [epg.kanya.io](https://epg.kanya.io/), for
  the programme listings, and [iptv-org/epg](https://github.com/iptv-org/epg), which several of them
  are built with.
- [AndroidX Media3](https://github.com/androidx/media), [Coil](https://github.com/coil-kt/coil)
  and [OkHttp](https://github.com/square/okhttp).
- [hls.js](https://github.com/video-dev/hls.js), bundled with the web app under the Apache 2.0
  licence (see `web/tv/vendor/`).
- [Anek Latin](https://fonts.google.com/specimen/Anek+Latin) by Ek Type, the app's typeface, used under the
  SIL Open Font License (see `licenses/`).

## Licence

Released under the [MIT Licence](LICENSE). The bundled typeface has its own licence in
`licenses/`, and hls.js its own in `web/tv/vendor/`.
