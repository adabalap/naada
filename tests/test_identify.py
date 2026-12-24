import json, logging, os, sys, unittest
from unittest import mock
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import identify

log = logging.getLogger("t")
CLIP = b"x" * 9000


def fake_saavn(params):
    q = params["q"].lower()
    res = [{"type": "song", "id": "1", "title": "Pranaamam", "album": "Janatha Garage", "artist": "Shankar Mahadevan"},
           {"type": "song", "id": "2", "title": "Pranam", "album": "Other", "artist": "X"}]
    return {"results": res if "pran" in q else []}

norm = lambda s: {k: s.get(k, "") for k in ("id", "title", "album", "artist")}


class R:
    def __init__(self, status, body): self.status_code, self._b, self.text = status, body, json.dumps(body)
    def json(self): return self._b


def gemini_reply(d):
    return R(200, {"candidates": [{"content": {"parts": [{"text": json.dumps(d)}]}}]})


SHAZAM_TRACK = {"track": {"title": "Pranaamam", "subtitle": "Shankar Mahadevan", "sections": [
    {"type": "SONG", "metadata": [{"title": "Album", "text": "Janatha Garage"}, {"title": "Released", "text": "2016"}]},
    {"type": "LYRICS", "text": ["line one", "line two"]}]}}


class Identify(unittest.TestCase):
    def test_shazam_first(self):
        shazam = lambda *a, **k: identify._shazam_track_to_guess(SHAZAM_TRACK["track"])
        gemini = mock.Mock()
        out = identify.identify(CLIP, "audio/mp4", {}, fake_saavn, norm, log, engines=[shazam, gemini])
        self.assertEqual(out["guess"]["engine"], "shazam")
        self.assertEqual(out["guess"]["film_or_album"], "Janatha Garage")
        self.assertEqual(out["matches"][0]["id"], "1")
        gemini.assert_not_called()

    def test_falls_back_to_gemini_when_shazam_finds_nothing(self):
        shazam = lambda *a, **k: {"confidence": "none", "engine": "shazam"}
        ans = {"title": "Pranaamam", "film_or_album": "Janatha Garage", "confidence": "medium"}
        with mock.patch("identify.requests.post", return_value=gemini_reply(ans)):
            out = identify.identify(CLIP, "audio/mp4", {"gemini_api_key": "k"}, fake_saavn, norm, log,
                                    engines=[shazam, identify.gemini_engine])
        self.assertEqual(out["tried"], ["shazam", "gemini"])
        self.assertEqual(out["guess"]["engine"], "gemini")
        self.assertEqual(out["matches"][0]["id"], "1")

    def test_nothing_recognised(self):
        none = lambda *a, **k: {"confidence": "none", "engine": "shazam"}
        out = identify.identify(CLIP, "audio/mp4", {}, fake_saavn, norm, log, engines=[none])
        self.assertEqual(out["matches"], [])

    def test_shazam_unavailable_uses_gemini(self):
        with mock.patch("identify.requests.post", return_value=gemini_reply({"title": "Pranaamam", "confidence": "high"})), \
             mock.patch.dict(sys.modules, {"shazamio": None}):
            out = identify.identify(CLIP, "audio/mp4", {"gemini_api_key": "k"}, fake_saavn, norm, log)
        self.assertEqual(out["tried"], ["gemini"])

    def test_bad_input_and_no_engines(self):
        self.assertEqual(identify.identify(b"x", "audio/mp4", {}, fake_saavn, norm, log)["error"], "too_short")
        self.assertEqual(identify.identify(CLIP, "audio/mp4", {}, fake_saavn, norm, log,
                                           engines=[identify.gemini_engine])["error"], "unavailable")


if __name__ == "__main__":
    unittest.main()
