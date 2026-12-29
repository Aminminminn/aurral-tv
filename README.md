# Aurral for TV

An unofficial app for [Aurral](https://github.com/lklynet/aurral) on Fire TV, Google TV and Android TV, with an interface in the style of Spotify's TV app: a picture and a few words about the item in focus, rows that move past a fixed outline, and Now Playing over a full-screen photo.

**This is a fork of [Aurral TV by hjman65](https://github.com/hjman65/Aurral-Google-TV) (v0.6.7).** Playback and the connection to the server are hjman65's; the interface is new. Not affiliated with or endorsed by Aurral, Aurral Pocket, Aurral TV or Spotify.

| | |
| --- | --- |
| ![Home](docs/screenshots/home.png) | ![Now Playing](docs/screenshots/now-playing.png) |
| ![An album](docs/screenshots/album.png) | ![The Library](docs/screenshots/library.png) |

## The remote

| Button | Does |
| --- | --- |
| **OK** | Opens or plays. **Hold** it, or press **Menu**, for Play next, Add to queue, Add to playlist, Start radio, Go to artist and more |
| **Back** | Goes back. From a main page: to the top bar, then Home, then out of the app |
| **Up** from the first row | To the top bar: Home, Search, Library, settings, and who is listening |
| **Play/Pause** | On every page and in the background. With nothing in the queue, it carries on where you left off on any device |
| **Fast forward / Rewind** | Next and previous song |
| **Any button** on Now Playing | Shows the controls. The progress bar is to the right of Play/Pause; on it, **Left** and **Right** seek |
| **OK** on the search field | Brings up keys to type with, and shows what they find beside them. **TV keyboard** among them opens the TV's own, for accents and for typing from a phone |
| **OK** on a line of the lyrics | Jumps to it |
| **More** on Now Playing | Everything about the song, and the **sleep timer** |

## Building

You need JDK 17 and the Android SDK with platform 37.1 (Android Studio installs both). In the project folder:

```sh
./gradlew :app:assembleRelease                 # app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleDebug                   # a debug build, which installs beside it
./gradlew :core:test :app:testDebugUnitTest    # the tests
```

On Windows, use `gradlew.bat`. If Gradle doesn't find the SDK, put its folder in `local.properties` as `sdk.dir=...`.

**Signing.** Android only installs an update that is signed with the same key as the app it replaces. The build looks for the key in `keystore.properties` in the project folder (git-ignored), then in `.aurral-tv` in your home folder:

```properties
storeFile=C:/Users/you/.aurral-tv/release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

**Back up that folder.** Without the key, an update means removing the app and signing in again. Without any key, release builds are signed with your debug key.

## Installing

1. On the Fire Stick, turn on **Settings → My Fire TV → Developer options → ADB debugging**. (On Google TV: **Settings → System → About**, press OK on the build seven times, then **Developer options → USB** or **Network debugging**.)
2. Download `aurral-tv.apk` and the profile for your TV from the [latest release](https://github.com/Aminminminn/aurral-tv/releases/latest): `aurral-tv-android9.dm` for Fire OS 7 and 8 and Android 9 to 11, `aurral-tv-android12.dm` for anything newer. Rename the profile to `aurral-tv.dm`. On the computer, with `adb` from the Android SDK's `platform-tools`:

   ```sh
   adb connect <tv-address>:5555
   adb install-multiple -r aurral-tv.apk aurral-tv.dm
   ```

   The first time, the TV asks whether to trust this computer. The profile has the TV compile the app right away. Without it (`adb install -r aurral-tv.apk`), the app takes twice as long to start and drops frames while it scrolls, until the TV compiles it during its first night.
3. Open **Aurral** on the TV.
4. Sign in with your server's address, then your username and password or a pairing code.

## Updates

The app updates itself from this repository's releases. It looks for a new version when it opens and every six hours, downloads it, and asks on Home, when nothing is playing, whether to install it. You stay signed in.

- The first time, the TV wants you to allow Aurral to install apps. The app takes you to that page.
- Fire OS, and Android before 12, ask once more at each update. That is Android's rule for apps from outside its store.
- **Settings → About** has a switch for it, and **Check for updates** to look at once.
- The app talks only to GitHub for this, and sends nothing about you or your server. It installs only what is signed with the same key as itself.

An app you built yourself, with your own key, refuses these updates. Versions before 1.1.0 can't update themselves, and need `adb` one last time.

**Making a release:** raise `versionCode` and `versionName` in `app/build.gradle.kts` and commit, then run `scripts/release.sh prepare` and `scripts/release.sh publish notes.md`. It checks the tests, the signature and the download.

## The test server

`testserver/` sets up a throwaway Aurral server with invented music, so that the app can be tried and tested without touching a real library. It needs Docker, Python 3 and ffmpeg.

```sh
python testserver/make_music.py                                    # once: 60 albums, 600 short songs
docker compose -f testserver/compose.yml up -d                     # http://localhost:3101
python testserver/setup.py                                         # the account, the scan, playlists and favorites
```

- The account is `tvtest`, with the password `tvtest-1234`.
- `AURRAL_TAG=nightly` before `docker compose` runs another version of the server.
- `setup.py` pauses the server's downloads. Otherwise, saving a chart playlist or requesting an album would really download it.
- For a TV to reach it: `adb reverse tcp:3101 tcp:3101`, then `localhost:3101` as the address in the app.
- `testserver/relay.py` stands in for a server that goes away, to see how the app copes.
- `docker compose -f testserver/compose.yml down -v` removes it all.

`LiveServerTest` runs against it with `AURRAL_TEST_URL=http://localhost:3101`, `AURRAL_TEST_USER=tvtest` and `AURRAL_TEST_PASSWORD=tvtest-1234`. Never point it at a real account: it records a play and overwrites the saved queue.

## Testing on a TV

These switches are set with `adb shell setprop`, before the app starts, and are gone when the TV restarts:

| | |
| --- | --- |
| `log.tag.AurralSilent DEBUG` | Plays without sound, whatever the TV's volume |
| `log.tag.AurralFocus DEBUG` | Writes where focus goes to `adb logcat -s AurralFocus` |

`./gradlew :app:assembleRelease -Pwalk` builds a release that can work itself with the remote's keys, for measuring how smoothly it scrolls and for random walks; see `app/src/walk`. It installs beside the real app. The results of the last full round are in [docs/evidence](docs/evidence/README.md).

## How it is put together

- `core`: plain Kotlin. The server's API, models, and counting plays.
- `app/playback`: Media3 player and media session.
- `app/ui`: Compose for TV. `components/Press.kt` is every pressable item and its outline, `components/Motion.kt` how pages scroll, `components/Hero.kt` the picture at the top, `components/FocusMemory.kt` how Back finds the item you left.

To take over fixes from the original: `git fetch upstream && git merge upstream/main`. `core` and `app/playback` are kept close to it for this reason; expect conflicts in `app/ui`.

## Known limits

- Flows, smart playlists and server settings are made in Aurral's web app.
- Playlists that sync from another service can't have their songs changed.
- English only.
- On Fire TV, the app's tile shows its logo squeezed into a square between two grey bars. A picture over the whole tile is only for apps from Amazon's store; for others Fire OS ignores the banner and makes the icon square. It also keeps its copy of the icon when an update brings a new one.
- Made for and tested on a Fire TV Stick 4K Max with Fire OS 7. Other TVs should work but haven't been tried.

## Licence

MIT; see [LICENSE](LICENSE). Aurral and its logo are by [lklynet](https://github.com/lklynet/aurral) (MIT). The typeface is [Figtree](https://github.com/erikdkennedy/figtree) (OFL). All notices are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and in the app under **Settings → Licences**.
