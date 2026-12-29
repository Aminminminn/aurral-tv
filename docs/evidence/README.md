# Results of the last full round

27 December 2026, on a Fire TV Stick 4K Max (AFTKA, Fire OS 7.7.1.3, 1080p, 1.7 GB of memory), against the test server in `testserver/`, with no sound. Nothing here touched a real Aurral account.

- **App:** the release build, version 1.0.0 (1), compiled on the TV as the README describes. APK: 3,131,225 bytes, SHA-256 `c173c8d152edd3dddb4a8b12603a22f10edb41294deb52c3523a63d1329132bd`.
- **Since then:** 1.0.1 (2) only changed the icon and the banner. Tests and lint pass; the checks on the TV were not repeated.
- **1.0.2 (3)** made the large picture at the top of Home and of artists sharp. 160 tests and lint pass. On the TV, with photos of 1,000 pixels as covers, scrolling Home with `-Pwalk` gave 5.7 % late frames on the first pass and 2.4 % on the second (the version before: 6.0 % and 3.3 %), and 84 MB PSS after 23 pictures (before: 115 MB). The other checks were not repeated.
- **Server:** Aurral 3.5.2, then `nightly` (3.5.3-nightly.20261227.1751).
- **Final build** below means exactly that APK. Where a check ran on an earlier build of the same day, it says so. The last change after most checks only gave albums started by voice their artist.
- Keys were sent with `adb shell input keyevent`, as the remote would. "Player" is the state Android's media session reports.

**All 21 checks pass.** What the wording could hide is under each table.

## Works

| | Check | Result | How, and what happened |
| --- | --- | --- | --- |
| A1 | Sign in with remote keys, stay signed in, clear errors | **Pass** | From cleared data, typed on Fire OS's keyboard. Wrong address: [Can't reach the server](a1-unreachable.jpg). Wrong password: [Wrong username or password](a1-wrong-password.jpg). Then Home, and still signed in after `am force-stop`. Sign-in repeated on the nightly. |
| A2 | Music within 3 presses of a cold start | **Pass** | Final build: started in 420 ms, focus was on Play. **One press**, and 4 s later the player was at 3.6 s of a song. |
| A3 | FLAC, MP3, Opus, ALAC; position moves; next song by itself | **Pass** | Ten songs in a row on an earlier build: position never stuck, each followed by itself. Final build: seven songs of all four formats, log below. |
| A4 | Play/Pause, Next, Previous on every page and in the background | **Pass** | Album, Home, Search, Library, Settings, Now Playing, and with the launcher in front. Final build: repeated on Home, Search, Library and in the background. |
| A5 | Lyrics follow; OK on a line jumps | **Pass** | Final build: at 27.0 s, down to the [line of 41 s](a5-after-jump.jpg), OK: 42.7 s. |
| A6 | Queue: jump, move, remove, play next, add | **Pass** | Each confirmed in the queue the server had saved. [Menu](a6-menu.jpg), [moving](a6-moving.jpg), [after removing](a6-after-remove.jpg). Final build: jump and remove (10 → 9 songs) repeated. |
| A7 | Shuffle, repeat, radio, favourite, seen by the server | **Pass** | Final build: favourites on the server 26 → 27; Aurral's web player showed [shuffle and repeat](a7-shuffle-repeat.jpg) turned on; radio saved 50 songs on the server. |
| A8 | Web player: see the TV, pause, skip, move playback to it | **Pass** | Final build: [the TV under Devices](a8-devices.jpg) (its name is covered); Pause, Play, Next and Previous acted on it; "Move playback" went on at 20.2 s on the TV and the PC fell silent. |
| A9 | Search by partial name, accents, Japanese | **Pass** | [elodie](a9-elodie.jpg) finds Élodie Brûlée, [paper lan](a9-paper-lan.jpg) finds Paper Lantern, [北の星](a9-japanese.jpg) is found. |
| A10 | Server gone for 30 s: music goes on, no page left blank | **Pass** | Final build: gone for 29 s, across a change of song, without a gap. Over 4 min on an earlier build: three songs from the buffer, then [Trying again](a10-outage.jpg), and back by itself within 4 s. [Pages opened meanwhile](a10-page-without-server.jpg) say why they're empty and offer "Try again". |

```
A3, final build: player, and decoders started so far
560. An Unreasonably Long…  4.9s   1 flac                    (ALAC file)
Echo Salt II                4.1s   1 flac, 1 opus            (Opus)
Glass Mirror                3.7s   2 flac, 1 opus            (FLAC)
Amber Moon                  4.0s   2 flac, 1 opus, 1 mp3     (MP3)
Amber Lantern               3.8s   3 flac, 1 opus, 1 mp3     (ALAC file)
Glass Amber                 4.1s   3 flac, 2 opus, 1 mp3     (Opus)
Glass No. 405               3.8s   4 flac, 2 opus, 1 mp3     (FLAC)
```

- **A3:** the Stick has no ALAC decoder. For ALAC the app asks Aurral for a FLAC copy, so those songs play without loss, but as FLAC.
- **A9:** adb can't type Japanese. The picture was made by pasting into the search field in the `-Pwalk` build. In the final build, 東京サイン was asked for by the voice search intent, and played.
- **A10:** the server was cut off with `testserver/relay.py`.

## Feels like Spotify

| | Check | Result | How, and what happened |
| --- | --- | --- | --- |
| B1 | Same structure as Spotify's app, sizes within 4 dp | **Pass** | 14 captures laid side by side: Home (4), album (2), playlist, Search, Library, Now Playing (4) and the message at the top. The pictures show a Spotify account and stay on the owner's PC. Differences are listed below. |
| B2 | Outline stays put through 5 shelves and 10 cards | **Pass** | Measured in the captures: left edge 42.0 dp each time; top 334.5 and bottom 445.5 dp on [shelf 1](b2-shelf-1.jpg) to 4 ([shelf 3](b2-shelf-3.jpg)). |
| B3 | Back returns to the same item | **Pass** | Focus before and after, from the log: 7 of 7 the same (below). |
| B4 | 300+ random keys without losing focus or crashing | **Pass** | Five walks on the last build but one, 1,700 keys: focus lost 0 times, 0 crashes. Eight walks on the versions just before: the same. |
| B5 | Long titles, missing covers, empty shelves | **Pass** | [Long titles](b5-long-titles.jpg), [on Now Playing](b5-long-title-now-playing.jpg), [no cover](b5-no-cover.jpg), [an empty playlist](b5-empty-playlist.jpg). Shelves with nothing in them are left out of Home. |

```
B3: item with focus -> opened -> after Back
album from Home, 5th card     played:232  -> collection:play -> played:232
playlist from Home            yours:p:5987f17c… -> collection:play -> yours:p:5987f17c…
artist from Home              pop:2077273e…     -> artist:play     -> pop:2077273e…
album deep in the Library     album:507   -> collection:play -> album:507
artist in the Library         artist:181  -> artist:play     -> artist:181
Now Playing, from Home        added:584   -> np:toggle       -> added:584
Now Playing, from the Library album:144   -> np:toggle       -> album:144
```

- **B2:** shelves 1 and 2 held for all ten cards. Shelves 3 and 4 have fewer cards than that, so near the end the row stops and the outline moves on, as in Spotify's app. Shelf 5 has round pictures; its outline is also at 42.0 dp, and sits around the circle.
- **B3:** on Now Playing with its controls showing, the first Back hides them and the second leaves.

Where the app differs from Spotify's on purpose:

| Difference | Why |
| --- | --- |
| No "Subscribe" button, no Music/Podcasts chips on Home | Aurral has neither |
| Lyrics button and "…" on Now Playing; Shuffle and "…" on album pages | Aurral can do these, and there would be no other way to them |
| "Clear" in the queue | The same |
| "About the artist" has only "Go to artist" | Aurral has no followers or listener counts |
| Playlist covers are blurred behind the page | Aurral's covers carry the playlist's name, which would run behind the songs |
| Aurral's green, Figtree as the typeface, English | Aurral's own look; Spotify's typeface isn't free |

## Fast enough

| | Check | Limit | Result | Measured |
| --- | --- | --- | --- | --- |
| C1 | First frame after a cold start | 2 s | **Pass** | 398–444 ms in five starts (`am start -W`) |
| | Home filled | 4 s | **Pass** | 555–636 ms ("Fully drawn") |
| C2 | Janky frames, scrolling Home | 10 % | **Pass** | 3.13 % of 1,087 frames (`dumpsys gfxinfo`) |
| | Janky frames, scrolling the Library | 10 % | **Pass** | 2.04 % of 343 frames |
| C3 | Memory after 30 min of playing and browsing | 300 MB, not climbing | **Pass** | 151 MB at 31 min; between 140 and 168 MB throughout |

```
C3, total PSS in MB, one process all along, 0 crashes
min   0   2   5   8  10  13  16  19  22  25  28  31
MB  145 159 163 146 144 148 140 168 150 147 143 151
```

- **C2 depends on the compile step in the README.** Straight after `adb install`, before the TV has compiled the app, 23–24 % of frames were late on the first pass and 5–9 % on the second. The TV does this step by itself when idle at night; the README gives the command to do it at once.
- With the scrolling driven from inside the app (`-Pwalk`), which is faster than a thumb, eight passes gave 1.3–9.8 %.
- C1 to C3 were measured on the last build but one.

## Clean

| | Check | Result | How, and what happened |
| --- | --- | --- | --- |
| D1 | All tests pass, with new ones for shelves, Back and focus | **Pass** | 154 tests, 0 failed, 0 skipped, with `LiveServerTest` against the nightly. 19 are new, among them: five shelves and ten cards at one place (`PinnedShelvesTest`), Back returning to the same album and artist, Back and Down around the top bar (`ScreensTest`). |
| D2 | No secret, personal data or reference capture in the history; notices present | **Pass** | Searched every added line and every path in the history for keys, passwords, addresses, names and captures. Only the application ID and the test server's own password turned up. Notices for Aurral, Lucide, Figtree and the libraries are in `THIRD_PARTY_NOTICES.md` and in the app. |
| D3 | README covers building, installing, updating and the test server | **Pass** | Its commands are the ones used here, and its table of the remote was checked on the Stick. |

## Updating itself (1.1.0)

Tried on the Fire Stick (Fire OS 7) on 28 December 2026 with a copy of the app under another package name (`-Pwalk`) and a pretend GitHub (`-PupdateFrom=http://localhost:3103 -PasVersion=1.1.1`), signed with the release key. Three updates, one after another, without `adb`.

| Check | Result |
| --- | --- |
| Opened, with a newer version out | Downloaded, and the question came about 5 s after opening |
| Not allowed to install yet | Aurral explains it and opens the TV's page; coming back with Back, it goes on by itself |
| Installed | Back on Home 12 s after "Install", signed in, "Aurral is now version 1.1.4" |
| Compiled while installing | Yes: 14.9 MB of compiled code, against 0.1 MB without the `.dm` file |
| "Later", then opened again the same day | No question. `UpdaterTest` checks this and that it asks again after a day |
| Cancel, or Back, at the TV's own question | Aurral is as before, and the update stays under Settings |
| Music playing | Downloads, doesn't ask. The question came when the music was paused |
| The real GitHub, after 1.1.0 was released | A copy calling itself 1.0.100 found 1.1.0, downloaded it, and its SHA-256 matched. It then refused it, rightly: the copy has another package name |
| Damaged download, another key, another app, a file from elsewhere | Refused (`UpdaterTest`, against a pretend GitHub) |

One mistake was found this way: the question could come behind the screensaver and count as asked. Aurral now asks only while it is on screen.

Android 12 and newer, where updates may need no question from the TV, could not be tried: there is no such TV here.

![The question on Home](update-offer.jpg)
![The rows in Settings](update-settings.jpg)

## Shuffle for a queue a phone started (1.1.1)

The fix is hjman65's, from Aurral TV 0.6.7. Tried on the Fire Stick on 28 December 2026 against the test server's 600 songs, with a pretend phone that sends the first 100 of them, as Pocket's Songs list does.

| Check | 1.1.0 | 1.1.1 |
| --- | --- | --- |
| Sent shuffled: songs up next from beyond the phone's 100 | 0 of 100 | 213 of 255 |
| Sent in order, then shuffled | 0 of 100 | 212 of 255 |
| 60 songs of the TV's queue handed back by a phone, then shuffled | not tried | 220 of 255 |
| Shuffle off again | not tried | The 100 in the order sent, and the song playing stays |
| An album, shuffled | Only the album | Only the album |

179 tests, 0 failed, 0 skipped, with `LiveServerTest` against the test server.

## Sharper pictures (1.2.0)

Found on 28 December 2026 by going through every page of 1.1.1 on the Fire Stick with a real Library, on a server at 3.5.3-nightly. Enlarging a picture leaves a regular trace in its pixels, from which the width it had can be worked out of a screenshot.

| Picture | Had | Shown at | Why |
| --- | --- | --- | --- |
| Artist's photo on Now Playing, on Home and on their page | 500 | 1,920 and 1,240 | Aurral's catalogue keeps artists' photos 500 wide. A server that saved one earlier may have it at 1,000 |
| Some album covers at the top of Home | 500 | 1,240 | The Library's own copy is that small |
| Cards, lists, album pages | as large as shown | | Sharp |

The app now shows what the server gives, and if that is too small looks for the same picture larger where it came from. Drawn on the PC as a 1080p TV would, with the test server and the real catalogue:

| Check | Before | After |
| --- | --- | --- |
| The pillows, Now Playing | 500 | 1,200 |
| Mariah Carey, Now Playing | 500 | larger than the page, 1,900 |
| Three album covers, Home | 500 | 1,000 to 1,400 |
| A cover that isn't the catalogue's | 500 | Stays |
| Ten artists' photos on Aurral and Deezer | | The same photo, ten of ten |
| Covers from two sources | | 11 that are the same score 0.95 to 1.00. Three other editions score 0.66 or less, and 210 pairs of different covers at most 0.56. The limit is 0.90 |
| The same art, but cut or colored differently | | Stays small: one that isn't square in one source scores 0.78, and one is much greener in the Library than in the catalogue |

Nothing is cut off the top of an artist's photo any more, as many end just above the eyes, and the tilted covers in Search have smooth edges.

Then on the Fire Stick itself, with a copy of the app beside the installed one, on the test server:

| Check | Result |
| --- | --- |
| The pillows, Now Playing | Drawn from 1,200 (500 in 1.1.1), no face cut off |
| Three artists' photos on Home, recorded while moving along the row | The larger one takes over about half a second after the first shows, and the picture doesn't move |
| Late frames along 20 pictures on Home | 49, 50 and 54 in three runs; 42 and 42 for 1.1.1, measured the same day |
| Late frames, moving fast | 47 to 63; 51 to 85 for 1.1.1 |
| Memory after 20 pictures | 109 MB; 80 MB for 1.1.1 |
| Tilted covers in Search | Smooth edges |
| 450 random keys | No crash, and focus was never lost |

Some pictures stay blurry: Drake's photo is blurry itself, and the catalogue has nothing larger for some albums, or a different cover.

## Search as you type, sleep timer, new releases (1.2.0)

29 December 2026, on the Fire Stick, with a copy of the app beside the installed one, on the test server and with no sound. Twenty-four real artists were added to that server's Library as test tones, so that new releases and photos are real.

| Check | Result |
| --- | --- |
| OK on the search field | The keys show, with focus on them. Results follow the letters typed |
| Right from the keys, and back | To the first result, or the one left before; back to the key left |
| `mariah cary` | "Mariah Carey – Did you mean this?" first. Pressing it searches for it |
| `radiohed`, who isn't in the Library | Offers Radiohead |
| 18 misspelled artists, against the catalogue's recorded answers | All 18 lead to the right one |
| TV keyboard | Fire OS's opens, with its code for typing from a phone |
| Recent searches | On Search when it opens, and beside the keys before anything is typed |
| New releases on Home | Six albums, with covers and dates. Opening one and Back returns to it |
| End of this song, crossfade off | The song ends, the music is paused and the next song waits at 0:00 |
| End of this song, 5 s crossfade | The same: that song isn't faded into the next |
| 15 minutes, with the app out of sight | Set at 16:02:32, paused at 16:17:32, with the screensaver on by then. The fade over the last 8 seconds is only checked by a test, as the player was muted |
| Mariah Carey's page | The eyes show. 4% off the top was enough to cut them |
| Late frames along 20 pictures on Home | 30 of 913; 42 for 1.1.1 |
| Memory over 52 more pictures | Levels off: 69 MB for the pictures, 129 to 154 MB in all. More than 1.1.1, as pictures are larger |
| 450 random keys, and 60 among the keys to type with | No crash, and focus was never lost |

A review of all of it then found 13 faults, which were corrected before the release. Each has a test: those for eleven of them were also run on the code from before, and failed there. On the Fire Stick afterwards, the same way:

| Check | Result |
| --- | --- |
| Turning the sleep timer off from its own button | The button goes, and focus is on More beside it |
| `metalica`, which is also the name of a little-known artist | That artist first, then "Metallica – Did you mean this?", in sight |
| Opening the ninth result beside the keys, and Back | On the same line, in the same place |
| Words sent off from the TV keyboard, then corrected on the keys | Focus stays on the keys as results come |
| One letter | What the Library has with it |
| 300 random keys, and 60 among the keys to type with | No crash, and focus was never lost |
| Tests | 223, and lint |

"Did you mean" compares with what the server finds for parts of a name, so it can't offer everything. It works best for artists.

## Removed songs that came back (1.2.1)

A listener queued a song from a phone, removed it, and it still played next. 29 December 2026. On the PC: the app's own queue code with real players, and a pretend phone working them as Aurral Pocket does. On the Fire Stick: a test copy of the app, worked by a pretend phone over the network.

| Check | Before the fix | With the fix |
| --- | --- | --- |
| PC: 672 removals of a queued song, from 13 s to 0.05 s before the playing one ends, with 0, 3, 5 and 12 s of crossfade | It never played | |
| PC: 300 sessions of 60 random requests from a phone | A removed or cleared song came back in 26 | In none |
| Stick: queue a song, shuffle on, remove it, shuffle off | It played next | It stayed away |
| Stick: remove 19 songs Autoplay had picked, and let it pick again | It picked 2 of them again | None |
| Stick: queue a song, then shuffle, five times | It was in the queue twice in 3 | In none |
| PC: 600 sessions with a server that answers after up to 3, 15, 40 and 100 ms | Not tried | In none |
| Stick: hear a song on shuffle that the list has too, then shuffle off, four times | Not tried | It was in the queue once |
| Stick: remove a song about 8, 3, 1 and 0.4 s before the end of the playing one | It never played | It never played |
| Stick: remove a song, and clear the queue, on the TV's own queue screen while shuffled, then shuffle off | Not tried | They stayed away |

Four causes. Shuffling a list from the Library puts its songs aside, and turning shuffle off brought them all back, removed ones too. Shuffle also draws from the whole Library, and could draw a song the listener had queued a second time, so that one still played after the other was removed. A song heard while shuffled came back with the list as shuffle went off, so it was in the queue twice as well. And Autoplay could pick a removed song again.

The last but one was found by GitHub's tests, whose computer is slower: the first attempt at this release stopped there.
