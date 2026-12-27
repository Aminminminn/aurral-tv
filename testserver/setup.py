"""Sets up the throwaway server: test account, Library scan, playlists. Safe to run again.

    docker compose up -d && python setup.py
"""
import json
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = "http://127.0.0.1:3101/api"
USER, PASSWORD = "tvtest", "tvtest-1234"  # Only ever for the throwaway server.
token = None


def call(method, path, body=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(BASE + path, method=method, headers=headers,
                                     data=None if body is None else json.dumps(body).encode())
    try:
        with urllib.request.urlopen(request, timeout=30) as answer:
            text = answer.read()
            return answer.status, json.loads(text) if text else None
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode(errors="replace")[:400]


if call("GET", "/health/bootstrap")[1]["onboardingRequired"]:
    print("onboarding", call("POST", "/onboarding/complete",
                             {"authUser": USER, "authPassword": PASSWORD, "downloadFolderPath": "/data/downloads/aurral"})[0])
status, login = call("POST", "/auth/login", {"username": USER, "password": PASSWORD})
print("login", status)
token = login["token"]


def songs():
    return call("GET", "/library?kind=tracks&pageSize=1&availableOnly=true")[1]["total"]


def favorite(kind, item):
    """What the server knows a favorite by."""
    return f"{kind}:" + urllib.parse.quote(item["identityKey"], safe="!'()*:")


def track(song):
    """A Library song as the playlist routes take it."""
    file = song["files"][0]
    return {"trackName": song["title"], "artistName": song["artistName"], "albumName": song["metadata"]["tags"]["album"],
            "durationMs": file["durationMs"], "libraryTrackId": str(song["id"]), "libraryAlbumId": str(file["albumId"])}


if __name__ == "__main__":
    # Saving a chart playlist or requesting an album has a server fetch real music. Never from here.
    print("downloads paused:", call("PUT", "/playlists/worker/settings", {"paused": True})[1]["settings"]["paused"])
    print("scan", call("POST", "/library/refresh", {"mode": "full"})[0])
    for _ in range(60):
        if songs() >= 600:
            break
        time.sleep(1)
    print("songs in the Library:", songs())

    library = [song for page in range(1, 7)
               for song in call("GET", f"/library?kind=tracks&page={page}&pageSize=100&availableOnly=true")[1]["tracks"]]
    fmt = lambda song: song["files"][0]["quality"]["format"]
    # A short song in each format, twice over: playing it through shows that they all play and follow on.
    formats = {}
    for song in sorted(library, key=lambda song: song["files"][0]["durationMs"]):
        formats.setdefault(fmt(song), []).append(song)
    each = [songs_of[i] for i in range(2) for songs_of in formats.values()]
    wanted = {
        "One of each format": each,
        "Morning coffee": library[::50],
        "夜のドライブ": library[7:307:10],
        "A playlist with a name that is far too long for any card, tile or heading on a television": library[3::60],
        "Nothing in here yet": [],
    }
    there = {playlist["name"] for playlist in call("GET", "/playlists/status")[1].get("staticPlaylists", [])}
    for name, tracks in wanted.items():
        if name not in there:
            print("playlist", name, call("POST", "/playlists/static-playlists", {"name": name, "tracks": [track(song) for song in tracks]})[0])
    print("formats", {name: len(found) for name, found in formats.items()})
    print("favorites", call("POST", "/library/favorites", {"ids": [favorite("song", song) for song in library[5::75]], "starred": True}))
