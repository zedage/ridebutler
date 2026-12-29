"""Brings a signed bundle to Google Play and gets the APK that Google signed. Called by .github/workflows/release.yml.

play.py version               prints the version in app/build.gradle.kts, after checking the texts for the release
play.py upload BUNDLE TRACK   everybody on the track gets the version (alpha: closed test, production: all)
play.py apk FILE              the APK for GitHub, with the same signature as on Google Play

PLAY_TOKEN: access token for the Google Play Developer API. A second run goes on where the first one stopped.
"""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
API = "https://androidpublisher.googleapis.com/"
APP = "androidpublisher/v3/applications/io.github.zedage.ridebutler"
NOTES_MAX = 500  # limit of Google
LANGUAGES = ["en-US", "de-DE", "fr-FR", "it-IT"]
APK_TRIES = 40
APK_WAIT_S = 15


class Refused(Exception):
    pass


def version(root=ROOT):
    """Name and code of the version."""
    text = (root / "app/build.gradle.kts").read_text()
    name = re.search(r'versionName = "(\d+\.\d+\.\d+)"', text)
    code = re.search(r"versionCode = (\d+)", text)
    if not name or not code:
        raise Refused("No version in app/build.gradle.kts")
    return name[1], int(code[1])


def notes(root=ROOT):
    """What is new, by language."""
    texts = {}
    for language in LANGUAGES:
        file = root / f"play/whatsnew/{language}.txt"
        text = file.read_text().strip() if file.exists() else ""
        if not 0 < len(text) <= NOTES_MAX:
            raise Refused(f"play/whatsnew/{language}.txt has {len(text)} characters, allowed are 1 to {NOTES_MAX}")
        texts[language] = text
    return texts


def signer(root=ROOT):
    """Fingerprint of the certificate that every published APK has to carry."""
    return (root / "play/signer.txt").read_text().strip()


def request(method, path, body=None, kind="application/json"):
    """Answer as bytes."""
    if body is not None and not isinstance(body, bytes):
        body = json.dumps(body).encode()
    call = urllib.request.Request(API + path, data=body, method=method)
    call.add_header("Authorization", "Bearer " + os.environ["PLAY_TOKEN"])
    if body is not None:
        call.add_header("Content-Type", kind)
    try:
        with urllib.request.urlopen(call, timeout=600) as answer:
            return answer.read()
    except urllib.error.HTTPError as e:
        raise Refused(f"Google Play: {e.code} {e.read().decode(errors='replace')[:2000]}") from None
    except OSError as e:
        raise Refused(f"No connection to Google Play: {e}") from None


def upload(bundle, track, code, texts, ask=request):
    """Returns False if the version was already there."""
    if not track:
        raise Refused("No track")
    edit = f"{APP}/edits/" + json.loads(ask("POST", f"{APP}/edits", {}))["id"]
    tracks = json.loads(ask("GET", f"{edit}/tracks")).get("tracks", [])
    there = {t["track"]: t.get("releases", []) for t in tracks}
    if track not in there:
        raise Refused(f"Google Play has no track {track}, only {', '.join(sorted(there))}")
    for release in there[track]:
        if str(code) in release.get("versionCodes", []) and release["status"] == "completed":
            ask("DELETE", edit)
            return False
    bundles = json.loads(ask("GET", f"{edit}/bundles")).get("bundles", [])
    if code not in [b["versionCode"] for b in bundles]:
        got = json.loads(ask("POST", f"upload/{edit}/bundles?uploadType=media", bundle.read_bytes(), "application/octet-stream"))
        if got["versionCode"] != code:
            raise Refused(f"The bundle has the version code {got['versionCode']}, not {code}")
    # Only languages that the entry in the store has, so that a missing translation there never stops a release
    listings = json.loads(ask("GET", f"{edit}/listings")).get("listings", [])
    known = {entry["language"] for entry in listings}
    news = [{"language": language, "text": text} for language, text in texts.items() if language in known]
    release = {"versionCodes": [str(code)], "status": "completed", "releaseNotes": news}
    ask("PUT", f"{edit}/tracks/{track}", {"track": track, "releases": [release]})
    ask("POST", f"{edit}:commit")
    return True


def apk(code, fingerprint, ask=request, sleep=time.sleep):
    """Google needs a moment to build it."""
    for _ in range(APK_TRIES):
        try:
            keys = json.loads(ask("GET", f"{APP}/generatedApks/{code}")).get("generatedApks", [])
        except Refused as e:
            if ": 404 " not in str(e):
                raise
            keys = []
        found = {k["certificateSha256Hash"].replace(":", "").lower(): k["generatedUniversalApk"]["downloadId"]
                 for k in keys if "generatedUniversalApk" in k}
        if fingerprint in found:
            return ask("GET", f"{APP}/generatedApks/{code}/downloads/{found[fingerprint]}:download?alt=media")
        if found:
            raise Refused(f"Google signs with another key: {', '.join(found)}. Phones could not update.")
        sleep(APK_WAIT_S)
    raise Refused("Google has not built the APK yet. Start the workflow again later.")


def main(args):
    name, code = version()
    match args:
        case ["version"]:
            notes()
            print(name)
        case ["upload", bundle, track]:
            is_new = upload(Path(bundle), track, code, notes())
            print(f"{name} ({code}) {'is now' if is_new else 'was already'} on {track}")
        case ["apk", file]:
            Path(file).write_bytes(apk(code, signer()))
        case _:
            raise Refused(__doc__)


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except Refused as e:
        sys.exit(str(e))
