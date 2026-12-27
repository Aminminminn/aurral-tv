"""Sets up the throwaway server: test account, Library scan, playlists. Safe to run again.

    docker compose up -d && python setup.py
"""
import json
import time
import urllib.error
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


if __name__ == "__main__":
    print("scan", call("POST", "/library/refresh", {"mode": "full"})[0])
    for _ in range(60):
        if songs() >= 600:
            break
        time.sleep(1)
    print("songs in the Library:", songs())
