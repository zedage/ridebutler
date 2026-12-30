"""python3 -m unittest discover scripts"""
import json
import re
import tempfile
import unittest
from pathlib import Path

import play


class Google:
    """Answers like the Google Play Developer API and notes what was asked."""

    def __init__(self, releases=(), bundles=(), apks=(), uploaded=20, fail=None, languages=("en-US", "de-DE")):
        self.releases, self.bundles, self.apks = list(releases), list(bundles), list(apks)
        self.uploaded, self.fail, self.languages, self.calls = uploaded, fail, languages, []

    def __call__(self, method, path, body=None, kind=None):
        name = path.removeprefix("upload/").removeprefix(play.APP)
        self.calls.append((method, name))
        if self.fail and self.fail in name:
            raise play.Refused("Google Play: 403 no")
        if method == "PUT":
            self.sent = body
        if (method, name) == ("POST", "/edits"):
            return b'{"id": "7"}'
        if name == "/edits/7/tracks":
            return json.dumps({"tracks": [{"track": "production"}, {"track": "alpha", "releases": self.releases}]}).encode()
        if name == "/edits/7/listings":
            return json.dumps({"listings": [{"language": x} for x in self.languages]}).encode()
        if name.startswith("/edits/7/bundles"):
            return json.dumps({"versionCode": self.uploaded} if method == "POST" else {"bundles": [{"versionCode": b} for b in self.bundles]}).encode()
        if name.startswith("/generatedApks/20/downloads/"):
            return b"apk " + name.encode()
        if name == "/generatedApks/20":
            answer = self.apks.pop(0)
            if isinstance(answer, Exception):
                raise answer
            return json.dumps({"generatedApks": answer}).encode()
        return b"{}"

    def did(self, method, part):
        return any(m == method and part in n for m, n in self.calls)


def key(fingerprint, download="d1"):
    return {"certificateSha256Hash": fingerprint, "generatedUniversalApk": {"downloadId": download}}


class UploadTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.bundle = Path(folder.name, "app.aab")
        self.bundle.write_bytes(b"x")

    def upload(self, google, track="alpha"):
        return play.upload(self.bundle, track, 20, {"en-US": "News", "de-DE": "Neues"}, google)

    def test_new_version(self):
        google = Google(releases=[{"versionCodes": ["19"], "status": "completed"}], bundles=[19])
        self.assertTrue(self.upload(google))
        self.assertTrue(google.did("POST", "/bundles"))
        notes = [{"language": "en-US", "text": "News"}, {"language": "de-DE", "text": "Neues"}]
        self.assertEqual([{"versionCodes": ["20"], "status": "completed", "releaseNotes": notes}], google.sent["releases"])
        self.assertEqual(("POST", "/edits/7:commit"), google.calls[-1])

    def test_only_languages_of_the_entry(self):
        google = Google(languages=["en-US"])
        self.assertTrue(self.upload(google))
        self.assertEqual([{"language": "en-US", "text": "News"}], google.sent["releases"][0]["releaseNotes"])

    def test_nothing_twice(self):
        google = Google(releases=[{"versionCodes": ["20"], "status": "completed"}], bundles=[20])
        self.assertFalse(self.upload(google))
        self.assertFalse(google.did("POST", "/bundles") or google.did("POST", ":commit"))

    def test_uploaded_but_not_on_the_track(self):
        for releases in ([], [{"versionCodes": ["20"], "status": "draft"}]):
            google = Google(releases=releases, bundles=[20])
            self.assertTrue(self.upload(google))
            self.assertFalse(google.did("POST", "/bundles"))
            self.assertTrue(google.did("POST", ":commit"))

    def test_refused_is_never_committed(self):
        for google in (Google(fail="/bundles"), Google(fail="/tracks/alpha"), Google(uploaded=21)):
            with self.assertRaises(play.Refused):
                self.upload(google)
            self.assertFalse(google.did("POST", ":commit"))

    def test_unknown_track(self):
        for track in ("", "aplha"):
            with self.assertRaises(play.Refused):
                self.upload(Google(), track)


class ApkTest(unittest.TestCase):
    def apk(self, *answers):
        self.waits = []
        return play.apk(20, "ab12", Google(apks=answers), self.waits.append)

    def test_waits_until_it_is_built(self):
        self.assertTrue(self.apk(play.Refused("Google Play: 404 no"), [], [key("AB:12")]).endswith(b"/d1:download?alt=media"))
        self.assertEqual(2, len(self.waits))

    def test_other_key_is_refused(self):
        with self.assertRaisesRegex(play.Refused, "another key"):
            self.apk([key("ff")])

    def test_the_right_one_of_two_keys(self):
        self.assertIn(b"/d2:", self.apk([key("ff"), key("ab12", "d2")]))

    def test_no_permission_does_not_wait(self):
        with self.assertRaisesRegex(play.Refused, "403"):
            self.apk(play.Refused("Google Play: 403 no"))
        self.assertEqual([], self.waits)

    def test_gives_up(self):
        with self.assertRaisesRegex(play.Refused, "not built"):
            self.apk(*[[]] * play.APK_TRIES)


class TextTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        (self.root / "app").mkdir()
        (self.root / "play/whatsnew").mkdir(parents=True)

    def test_version(self):
        gradle = self.root / "app/build.gradle.kts"
        gradle.write_text('versionCode = 20\nversionName = "0.14.0"\n')
        self.assertEqual(("0.14.0", 20), play.version(self.root))
        gradle.write_text('versionCode = 20\nversionName = "$(x)"\n')
        with self.assertRaises(play.Refused):
            play.version(self.root)

    def test_notes_that_google_would_refuse(self):
        folder = self.root / "play/whatsnew"
        for language in play.LANGUAGES:
            (folder / f"{language}.txt").write_text("x" * 500 + "\n")
        self.assertEqual({language: "x" * 500 for language in play.LANGUAGES}, play.notes(self.root))
        for text in ("", "x" * 501):
            (folder / "it-IT.txt").write_text(text)
            with self.assertRaisesRegex(play.Refused, "it-IT"):
                play.notes(self.root)
        (folder / "it-IT.txt").unlink()
        with self.assertRaisesRegex(play.Refused, "it-IT"):
            play.notes(self.root)

    def test_the_real_files(self):
        play.version()
        play.notes()
        for file in play.ROOT.glob("play/listing*.md"):
            short, full = re.findall(r"```text\n(.*?)\n```", file.read_text(), re.DOTALL)
            self.assertLessEqual(len(short), 80, file.name)
            self.assertLessEqual(len(full), 4000, file.name)
        self.assertRegex(play.signer(), "^[0-9a-f]{64}$")


if __name__ == "__main__":
    unittest.main()
