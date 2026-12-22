# Airwave IPTV

A live-TV app for Android phones and Android TV, built on the public
[iptv-org](https://iptv-org.github.io/) channel list. One APK runs on both: touch on a phone,
remote on a TV.

Malayalam channels come first, then the rest of India, then the world. Movies, music and
entertainment lead every list, and every channel in the iptv-org list is reachable.

## Install

`AirwaveIPTV-1.1.apk` in this folder is ready to install.

**Phone:** copy the APK to the phone, open it from the Files app and allow the install.

**Android TV, with a USB stick:** copy the APK to the stick, plug it into the TV, and open it
with a file manager on the TV (for example "File Commander" or "X-plore" from the Play Store).
The TV asks once to allow installs from that file manager.

**Android TV, without a stick:** install "Send Files to TV" on both the phone and the TV, send
the APK from the phone, and open it on the TV.

**Android TV, from this Mac:** turn on Developer options and Network debugging on the TV, then

```
adb connect <tv-ip-address>
adb install -r AirwaveIPTV-1.1.apk
```

The app appears on the TV home screen with its own banner.

## Using it

| | Phone | TV remote |
|---|---|---|
| Play a channel | Tap | OK |
| Add or remove a favourite | Touch and hold | Hold OK |
| Change channel while watching | Tap the picture, then the arrows | Up / Down, or CH+ / CH- |
| Channel list while watching | Tap the picture | OK |
| Leave | Back | Back |

Home shows rows; the last card of a long row opens the full list. Browse lists every category,
language and country. Search finds a channel by name (on TV it has its own letter grid, so the
system keyboard never covers the results).

## How the channel list stays current

The app downloads three files published by iptv-org and rebuilds its catalogue from them:

| File | Used for |
|---|---|
| `iptv/index.m3u` | Every channel: name, logo, category, stream address |
| `iptv/index.language.m3u` | Which language each channel is in |
| `api/streams.json` | Backup stream addresses for the same channel |

It checks when the app opens and again whenever it comes to the front, at most every six hours.
The server answers "unchanged" when nothing was edited, so a check costs almost nothing. A copy
is kept on the device, so the app opens instantly and still works if the check fails.
Settings has "Check for changes now".

Only the first file is required. If the other two are missing or change shape, the app carries
on without languages or backups instead of breaking.

Many channels have several stream addresses of different quality. Just before a channel plays,
the app checks them all at once and starts with the sharpest one that answers; dead addresses go
to the back of the queue. If the one playing stops, the next is tried before any error is shown.

## Your own additions

`app/src/main/assets/extra_channels.json` is laid over the iptv-org list. Use it to:

- give a listed channel extra stream addresses (they are tried along with the list's own),
- add a "Watch on YouTube" button to a channel whose broadcaster streams there,
- add a channel the list does not have,
- hide a channel.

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

`id` is the channel's iptv-org id, with or without the `@feed` part; search the channel on
[iptv-org.github.io](https://iptv-org.github.io/) to find it. Only add streams that the broadcaster
serves openly. YouTube streams are opened in the YouTube app, because YouTube only allows playback
in its own player.

To change these without rebuilding the app, put the file somewhere public (for example in your
GitHub repository) and set `EXTRAS_URL` in `data/Repo.kt` to its raw address. The app then follows
it the same way it follows the iptv-org lists.

## Changing things

| To change | Edit |
|---|---|
| App name | `app/src/main/res/values/strings.xml` |
| Which rows Home shows, and their order | `CatalogBuilder.organize()` in `data/CatalogBuilder.kt` |
| Channels pinned to the front of the Malayalam row | `MALAYALAM_FIRST` in the same file |
| Extra links, YouTube buttons, your own channels, hidden channels | `app/src/main/assets/extra_channels.json` |
| Where the list is downloaded from | the three URLs at the top of `data/Repo.kt` |
| How often it checks | `STALE_AFTER_MS` in `data/Repo.kt` |
| Colours and type | `ui/Theme.kt` |
| Icon and TV banner | PNGs under `app/src/main/res/mipmap-*` and `drawable-*` |

## Building

Open the folder in Android Studio and press Run, or from a terminal:

```
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`.
You need JDK 17 or newer and the Android SDK (Android Studio installs both; it will offer to
download Platform 37.2 the first time).

Builds are signed with `sideload.keystore`, a key generated for this project. Keep it with the
project: Android only installs an update over an existing app when both are signed with the same
key. It is meant for installing on your own devices, not for publishing to a store.

## Where things are

```
app/src/main/java/com/airwave/iptv/
  AirwaveApp.kt            start-up, logo loading
  MainActivity.kt       tabs: side menu on TV, bottom bar on phone
  GridActivity.kt       the full list behind "See all" and Browse
  PlayQueue.kt          the list the player zaps through
  data/
    Repo.kt             downloads the lists and keeps them fresh
    M3uParser.kt        reads the playlists
    StreamsJson.kt      reads the backup-stream file
    CatalogBuilder.kt   merges them and decides what goes where
    CatalogCache.kt     the copy kept on the device
    Extras.kt           reads extra_channels.json
    LinkProbe.kt        picks the sharpest working link before playing
    UserStore.kt        favourites and recently watched
  ui/
    Theme.kt            colours, type, phone and TV sizes
    Components.kt       cards, buttons, remote and touch handling
    Logo.kt             logo plates that adapt to each logo
    Screens.kt          Home, Browse, Favourites, Search, Settings
    YouTube.kt          hands a channel's YouTube stream to the YouTube app
  player/
    PlayerSession.kt    playback, backup streams, remote keys
    PlayerScreen.kt     what is drawn over the picture
    PlayerActivity.kt   full-screen window
```

## Tests

```
./gradlew testDebugUnitTest
```

runs without a device: the catalogue logic against a small sample list, and the real screens
rendered off-screen and driven with remote keys (pictures land in `app/build/outputs/screens`).

Two optional switches use live data:

```
./gradlew testDebugUnitTest -Piptv.data=/folder/with/the/three/downloaded/files
./gradlew testDebugUnitTest -Piptv.live=true     # plays real streams over the network
```

## Good to know

- The streams belong to their broadcasters. Some are offline at times and some only play in
  their home country; the app marks the latter where the list says so.
- Adult channels in the list are left out.
- The typeface is Anek Latin (SIL Open Font License); see `licenses/`.
- Needs Android 7.0 or newer.
