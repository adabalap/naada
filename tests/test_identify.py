import json, logging, os, sys, unittest
from unittest import mock
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import identify

log = logging.getLogger("t")

def fake_saavn(params):
    q = params["q"].lower()
    res = [{"type": "song", "id": "1", "title": "Pranaamam", "album": "Janatha Garage", "artist": "Shankar Mahadevan"},
           {"type": "song", "id": "2", "title": "Pranam", "album": "Other", "artist": "X"}]
    return {"results": res if "pran" in q else []}

norm = lambda s: {k: s.get(k, "") for k in ("id", "title", "album", "artist")}

class R:
    def __init__(self, status, body): self.status_code, self._b, self.text = status, body, json.dumps(body)
    def json(self): return self._b

class Identify(unittest.TestCase):
    def test_gemini_guess_then_saavn_match(self):
        ans = {"title": "Pranaamam", "artist": "Shankar Mahadevan", "film_or_album": "Janatha Garage", "confidence": "high"}
        body = {"candidates": [{"content": {"parts": [{"text": json.dumps(ans)}]}}]}
        with mock.patch("identify.requests.post", return_value=R(200, body)):
            out = identify.identify(b"x" * 9000, "audio/mp4", {"gemini_api_key": "k"}, fake_saavn, norm, log)
        self.assertEqual(out["guess"]["engine"], "gemini")
        self.assertEqual(out["matches"][0]["id"], "1")

    def test_no_music(self):
        body = {"candidates": [{"content": {"parts": [{"text": '{"confidence":"none"}'}]}}]}
        with mock.patch("identify.requests.post", return_value=R(200, body)):
            out = identify.identify(b"x" * 9000, "audio/mp4", {"gemini_api_key": "k"}, fake_saavn, norm, log)
        self.assertEqual(out["matches"], [])

    def test_too_short_and_unavailable(self):
        self.assertEqual(identify.identify(b"x", "audio/mp4", {}, fake_saavn, norm, log)["error"], "too_short")
        self.assertEqual(identify.identify(b"x" * 9000, "audio/mp4", {}, fake_saavn, norm, log)["error"], "unavailable")

if __name__ == "__main__":
    unittest.main()
