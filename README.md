<p align="center">
  <img src="docs/icon.png" width="128" alt="Airwave IPTV logo">
</p>

<h1 align="center">Airwave IPTV</h1>

<p align="center">
  Live TV for Android phones and Android TV, built on the public
  <a href="https://iptv-org.github.io/">iptv-org</a> channel list.<br>
  One app for both: touch on a phone, remote on a TV.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0 or newer">
  <img src="https://img.shields.io/badge/Android%20TV-ready-0E4A4F" alt="Android TV ready">
  <img src="https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/License-MIT-E8BC5E" alt="MIT licence">
</p>

<p align="center">
  <img src="docs/showcase.png" alt="Airwave IPTV on a television and a phone">
</p>

## Contents

- [What it does](#what-it-does)
- [Screenshots](#screenshots)
- [Install](#install)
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

- **Every channel in the iptv-org list**, more than 13,000 at the time of writing, organised by
  category, language and country, with search.
- **Malayalam and India first.** Home opens on Malayalam channels, then the rest of India, then
  the world. Movies, music and entertainment lead every list.
- **Follows the list by itself.** When iptv-org adds, repairs or removes a link, the app picks it
  up within hours. No rebuild, no manual playlist import.
- **Picks the best link.** Channels often have several stream addresses. The app checks them just
  before playing, starts with the sharpest one that answers, and falls back to the next if it stops.
- **A real TV interface.** Side menu, rows that remember where you were, a letter grid for search
  that never hides the results, and channel zapping with Up and Down.
- **Favourites and recently watched**, kept on the device.
- **Your own additions.** One small file adds a stream, a "Watch on YouTube" button or a channel of
  your own, or hides a channel.
- **No account, no ads, no tracking.** The app talks to iptv-org, to the logo hosts and to the
  stream you are watching, and to nothing else.

## Screenshots

**Television**

| Home | Browse | Search |
|---|---|---|
| ![Home on a TV](docs/screenshots/tv-home.png) | ![Browse on a TV](docs/screenshots/tv-browse.png) | ![Search on a TV](docs/screenshots/tv-search.png) |

**Phone**

<p>
  <img src="docs/screenshots/phone-home.png" width="230" alt="Home on a phone">
  <img src="docs/screenshots/phone-browse.png" width="230" alt="Browse by language on a phone">
  <img src="docs/screenshots/phone-search.png" width="230" alt="Search on a phone">
</p>

Channel logos are loaded from the list while the app runs and are left out of these pictures.

## Install

Download the latest `AirwaveIPTV-x.y.apk` from the [Releases page](../../releases/latest), or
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

## Using it

| | Phone | TV remote |
|---|---|---|
| Play a channel | Tap | OK |
| Add or remove a favourite | Touch and hold | Hold OK |
| Change channel while watching | Tap the picture, then the arrows | Up / Down, or CH+ / CH- |
| Open the channel list while watching | Tap the picture | OK |
| Watch the broadcaster's YouTube stream, where there is one | YouTube button | Watch on YouTube |
| Step back | Back | Back |

Home shows rows; the last card of a long row opens the full list. Browse lists every category,
language and country. Settings shows when the list was last checked and has
"Check for changes now".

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

Adult channels in the list are left out.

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
  "hidden": ["SomeChannel.in"]
}
```

| Field | Meaning |
|---|---|
| `id` | The channel's iptv-org id, with or without the `@feed` part. Find it by searching the channel on [iptv-org.github.io](https://iptv-org.github.io/). Leave it out to add a new channel. |
| `streams` | Stream addresses, tried along with the list's own. A stream can be a plain address or an object with `url`, `userAgent` and `referrer`. |
| `youtube` | The broadcaster's own live stream on YouTube. Adds a button that opens it in the YouTube app. |
| `name`, `logo`, `country`, `categories`, `languages` | Describe a new channel, or override what the list says. |
| `hidden` | Ids of channels to leave out of the app. |

Only add streams that a broadcaster serves openly. YouTube streams are opened in the YouTube app
because YouTube allows playback only in its own player.

To change these without rebuilding, host the file somewhere public and put its raw address in
`EXTRAS_URL` in `data/Repo.kt`. The app then follows it the same way it follows the iptv-org lists.

### Change the rest

| To change | Edit |
|---|---|
| Which rows Home shows, and their order | `CatalogBuilder.organize()` in `data/CatalogBuilder.kt` |
| Channels pinned to the front of the Malayalam row | `MALAYALAM_FIRST` in the same file |
| Where the list is downloaded from | the URLs at the top of `data/Repo.kt` |
| How often it checks | `STALE_AFTER_MS` in `data/Repo.kt` |
| App name | `app/src/main/res/values/strings.xml` |
| Colours and type | `ui/Theme.kt` |
| Icon and TV banner | PNGs under `app/src/main/res/mipmap-*`, `drawable-*` |

The home screen is built for a Malayalam-speaking household, but nothing else is: change
`organize()` and it becomes a Tamil-first, Hindi-first or sports-first app.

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

Android installs an update over an existing app only when both are signed with the same key, so
use one key for every release you hand out.

1. Create a key once:

   ```
   keytool -genkeypair -keystore my-release.keystore -alias airwave -keyalg RSA -keysize 2048 -validity 18250
   ```

2. Copy `keystore.properties.example` to `keystore.properties` and fill in the key's details.

Both the key and `keystore.properties` are ignored by git and must stay out of the repository.
Without them the build still works and signs with the debug key, which is fine for trying the app
but not for releases.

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

## Project layout

```
app/src/main/
  assets/extra_channels.json     your additions on top of the list
  java/com/airwave/iptv/
    AirwaveApp.kt                start-up, logo loading
    MainActivity.kt              tabs: side menu on TV, bottom bar on phone
    GridActivity.kt              the full list behind "See all" and Browse
    PlayQueue.kt                 the list the player zaps through
    data/
      Repo.kt                    downloads the lists and keeps them fresh
      M3uParser.kt               reads the playlists
      StreamsJson.kt             reads the backup-stream file
      CatalogBuilder.kt          merges them and decides what goes where
      CatalogCache.kt            the copy kept on the device
      Extras.kt                  reads extra_channels.json
      LinkProbe.kt               picks the sharpest working link before playing
      UserStore.kt               favourites and recently watched
    ui/
      Theme.kt                   colours, type, phone and TV sizes
      Components.kt              cards, buttons, remote and touch handling
      Logo.kt                    logo plates that adapt to each logo
      Screens.kt                 Home, Browse, Favourites, Search, Settings
      YouTube.kt                 hands a YouTube stream to the YouTube app
    player/
      PlayerSession.kt           playback, backup links, remote keys
      PlayerScreen.kt            what is drawn over the picture
      PlayerActivity.kt          full-screen window
app/src/test/                    tests and a small sample list
docs/                            images used in this file
```

Built with Kotlin, Jetpack Compose, [Media3 ExoPlayer](https://github.com/androidx/media) for
playback, [Coil](https://github.com/coil-kt/coil) for logos and
[OkHttp](https://github.com/square/okhttp) for downloads. There is no server and no database:
the catalogue is rebuilt from the published lists.

## Status and roadmap

The app is young. It runs on Android phones, and the TV interface is covered by the automated
tests above; reports from more TV models are welcome.

Not built yet, and good places to help:

- A programme guide (iptv-org runs a separate guide project that could feed it).
- Picture-in-picture on phones.
- Casting to a Chromecast.
- A quality picker in the player.
- RTMP and RTSP streams (a handful of channels in the list use them).
- Menus in Malayalam and other languages.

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
You are responsible for making sure that watching a stream is permitted where you live. If you own
a stream and want it removed, iptv-org handles removal requests for its list.

## Acknowledgements

- [iptv-org](https://github.com/iptv-org) and its contributors, for the channel list.
- [AndroidX Media3](https://github.com/androidx/media), [Coil](https://github.com/coil-kt/coil)
  and [OkHttp](https://github.com/square/okhttp).
- [Anek Latin](https://fonts.google.com/specimen/Anek+Latin) by Ek Type, the app's typeface, used under the
  SIL Open Font License (see `licenses/`).

## Licence

Released under the [MIT Licence](LICENSE). The bundled typeface has its own licence in
`licenses/`.
