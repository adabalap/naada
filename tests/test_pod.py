"""
Podcast blueprint tests. Upstreams are mocked, so these run offline:

    python tests/test_pod.py
"""
import hashlib
import os
import sys
import tempfile
import unittest
from unittest import mock

os.environ["NAADA_TOKEN"] = "test-token"
os.environ.setdefault("NAADA_DB", os.path.join(tempfile.mkdtemp(), "library.db"))
os.environ["PODCASTINDEX_KEY"] = "KEY123"
os.environ["PODCASTINDEX_SECRET"] = "SECRET456"
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app as naada  # noqa: E402
import pod           # noqa: E402

H = {"X-Naada-Token": "test-token"}

RSS = b"""<?xml version="1.0"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
<channel>
  <title>Telugu Kathalu</title><language>te</language>
  <itunes:author>Kathalu Team</itunes:author>
  <itunes:image href="http://cdn.example.org/show.jpg"/>
  <item>
    <title>Episode &amp; One</title><guid>ep-1</guid>
    <pubDate>Mon, 01 Dec 2025 10:00:00 GMT</pubDate>
    <itunes:duration>01:02:03</itunes:duration>
    <description>&lt;p&gt;Notes &lt;b&gt;here&lt;/b&gt;&lt;/p&gt;</description>
    <enclosure url="http://media.example.org/ep1.mp3" type="audio/mpeg" length="1"/>
  </item>
  <item>
    <title>Old http-only host</title><guid>ep-2</guid>
    <pubDate>Sun, 30 Nov 2025 10:00:00 GMT</pubDate>
    <enclosure url="http://insecure.example.net/ep2.mp3" type="audio/mpeg" length="1"/>
  </item>
  <item><title>No audio</title><guid>ep-3</guid></item>
</channel></rss>"""


class Resp:
    def __init__(self, json_data=None, content=b"", status=200):
        self._j, self.content, self.status_code = json_data, content, status
        self.ok = status < 400

    def json(self):
        return self._j

    def raise_for_status(self):
        if self.status_code >= 400:
            import requests
            raise requests.HTTPError(response=self)


def fake_get(url, params=None, headers=None, timeout=None, **kw):
    if url.startswith(pod.PI_BASE + "/search/byterm"):
        assert headers["X-Auth-Key"] == "KEY123"
        want = hashlib.sha1(("KEY123" + "SECRET456" + headers["X-Auth-Date"]).encode()).hexdigest()
        assert headers["Authorization"] == want
        return Resp({"status": "true", "feeds": [
            {"id": 11, "title": "Telugu Show", "author": "A", "language": "te", "artwork": "http://img.example.org/a.jpg",
             "url": "https://feeds.example.org/te.xml", "episodeCount": 5},
            {"id": 12, "title": "English Show", "author": "B", "language": "en-US", "image": "https://img.example.org/b.jpg"},
            {"id": 13, "title": "Dead", "language": "te", "dead": 1},
        ]})
    if url.startswith(pod.PI_BASE + "/episodes/byfeedid"):
        return Resp({"items": [
            {"id": 901, "title": "Ep A", "datePublished": 1700000000, "duration": 1800,
             "enclosureUrl": "https://cdn.example.org/a.mp3", "enclosureType": "audio/mpeg", "feedLanguage": "te"},
            {"id": 902, "title": "Ep B", "datePublished": 1700100000, "duration": "00:30:00",
             "enclosureUrl": "https://cdn.example.org/b.mp3"},
        ]})
    if url.startswith(pod.PI_BASE + "/podcasts/byfeedid"):
        return Resp({"feed": {"id": 11, "title": "Telugu Show", "author": "A", "language": "te",
                              "image": "https://img.example.org/a.jpg", "url": "https://feeds.example.org/te.xml"}})
    if url.startswith(pod.PI_BASE + "/podcasts/trending"):
        assert params["lang"] == "te"
        return Resp({"feeds": [{"id": 21, "title": "Trending Telugu", "language": "te"}]})
    if url.startswith(pod.ITUNES_SEARCH):
        return Resp({"results": [
            {"collectionName": "iTunes Show", "artistName": "X", "feedUrl": "https://f.example.org/i.xml",
             "artworkUrl600": "https://img.example.org/i.jpg", "trackCount": 3},
            {"collectionName": "No feed"},
        ]})
    if "example.org/feed.xml" in url:
        return Resp(content=RSS)
    raise AssertionError("unexpected GET " + url)


def fake_head(url, timeout=None, allow_redirects=True):
    if "insecure.example.net" in url:
        import requests
        raise requests.ConnectionError("no tls")
    return Resp()


class Pod(unittest.TestCase):
    def setUp(self):
        self.c = naada.app.test_client()
        pod._search_cache = pod._TTLCache()
        pod._episode_cache = pod._TTLCache()
        pod._https_hosts = pod._TTLCache()
        self.p1 = mock.patch.object(pod._session, "get", side_effect=fake_get)
        self.p2 = mock.patch.object(pod._session, "head", side_effect=fake_head)
        self.get = self.p1.start(); self.p2.start()

    def tearDown(self):
        mock.patch.stopall()

    def test_search_podcastindex_with_language_filter(self):
        j = self.c.get("/api/v1/pod/search?q=katha&lang=te", headers=H).get_json()
        self.assertEqual(j["source"], "podcastindex")
        self.assertEqual([s["title"] for s in j["shows"]], ["Telugu Show"])   # en + dead filtered out
        s = j["shows"][0]
        self.assertEqual(s["image"], "https://img.example.org/a.jpg")          # forced https
        self.assertEqual((s["feed_id"], s["id"]), ("11", "pod:show:pi11"))
        # cached second time
        n = self.get.call_count
        self.assertTrue(self.c.get("/api/v1/pod/search?q=katha&lang=te", headers=H).get_json()["cached"])
        self.assertEqual(self.get.call_count, n)

    def test_search_falls_back_to_itunes(self):
        with mock.patch.dict(os.environ, {"PODCASTINDEX_KEY": "", "PODCASTINDEX_SECRET": ""}):
            j = self.c.get("/api/pod/search?q=news", headers=H).get_json()
        self.assertEqual(j["source"], "itunes")
        self.assertEqual(len(j["shows"]), 1)
        self.assertEqual(j["shows"][0]["feed_url"], "https://f.example.org/i.xml")

    def test_requires_token_and_query(self):
        self.assertEqual(self.c.get("/api/v1/pod/search?q=news").status_code, 401)
        self.assertEqual(self.c.get("/api/v1/pod/search?q=a", headers=H).status_code, 400)

    def test_episodes_by_feed_id_norm_shape_and_stream(self):
        j = self.c.get("/api/v1/pod/episodes?feed_id=11", headers=H).get_json()
        eps = j["episodes"]
        self.assertEqual([e["title"] for e in eps], ["Ep B", "Ep A"])         # newest first
        e = eps[1]
        for k in ("id", "title", "artist", "album", "image", "duration", "url", "language", "year"):
            self.assertIn(k, e)
        self.assertTrue(e["id"].startswith("pod:pi11:"))
        self.assertEqual((e["duration"], eps[0]["duration"]), (1800, 1800))
        self.assertEqual(e["album"], "Telugu Show")
        # /api/v1/stream resolves pod ids without touching JioSaavn
        s = self.c.get(f"/api/v1/stream/{e['id']}", headers=H).get_json()
        self.assertEqual(s["url"], "https://cdn.example.org/a.mp3")

    def test_rss_feed_https_and_flagging(self):
        j = self.c.get("/api/v1/pod/episodes?feed_url=https://example.org/feed.xml", headers=H).get_json()
        self.assertEqual(j["show"]["title"], "Telugu Kathalu")
        self.assertEqual(j["show"]["image"], "https://cdn.example.org/show.jpg")
        eps = j["episodes"]
        self.assertEqual(len(eps), 2)                                          # item without enclosure skipped
        ok = next(e for e in eps if e["title"] == "Episode & One")
        self.assertEqual(ok["url"], "https://media.example.org/ep1.mp3")       # upgraded, host has https
        self.assertEqual(ok["duration"], 3723)
        self.assertEqual(ok["description"], "Notes here")
        self.assertTrue(ok["playable"])
        bad = next(e for e in eps if e["title"] == "Old http-only host")
        self.assertEqual((bad["url"], bad["playable"], bad["warning"]), ("", False, "no_https"))
        self.assertEqual(j["unplayable"], 1)
        self.assertNotIn("http://", str(j).replace("https://", ""))

    def test_rss_without_feedparser(self):
        with mock.patch.object(pod, "feedparser", None):
            j = self.c.get("/api/v1/pod/episodes?feed_url=https://example.org/feed.xml&x=1", headers=H).get_json()
        self.assertEqual(j["show"]["title"], "Telugu Kathalu")
        self.assertEqual(j["show"]["image"], "https://cdn.example.org/show.jpg")
        ok = next(e for e in j["episodes"] if e["title"] == "Episode & One")
        self.assertEqual((ok["duration"], ok["description"], ok["url"]), (3723, "Notes here", "https://media.example.org/ep1.mp3"))
        self.assertGreater(ok["published"], 1700000000)

    def test_trending_language(self):
        j = self.c.get("/api/v1/pod/trending?lang=te", headers=H).get_json()
        self.assertEqual(j["shows"][0]["title"], "Trending Telugu")

    def test_saved_episode_keeps_url_in_library(self):
        ep = {"id": "pod:u1:abc", "title": "Saved", "url": "https://cdn.example.org/s.mp3", "kind": "podcast"}
        self.c.put("/api/v1/library/likes/pod:u1:abc", json=ep, headers=H)
        lib = self.c.get("/api/v1/library", headers=H).get_json()
        saved = next(s for s in lib["likes"] if s["id"] == "pod:u1:abc")
        self.assertEqual((saved["url"], saved["kind"]), ("https://cdn.example.org/s.mp3", "podcast"))

    def test_health(self):
        j = self.c.get("/api/pod/health", headers=H).get_json()
        self.assertEqual((j["podcastindex"], j["itunes"], j["feedparser"], j["ok"]), ("ok", "ok", "ok", True))

    def test_duration_parsing(self):
        self.assertEqual([pod._parse_duration(v) for v in (None, 90, "90", "1:30", "01:00:00", "junk")],
                         [0, 90, 90, 90, 3600, 0])


if __name__ == "__main__":
    unittest.main(verbosity=1)
