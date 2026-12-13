"""Daily briefing tests (all upstreams mocked):  python tests/test_briefing.py"""
import os
import sys
import tempfile
import time
import unittest
from datetime import datetime, timedelta, timezone
from unittest import mock

os.environ["NAADA_TOKEN"] = "test-token"
os.environ.setdefault("NAADA_DB", os.path.join(tempfile.mkdtemp(), "library.db"))
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app as naada  # noqa: E402
import briefing      # noqa: E402
import pod           # noqa: E402

H = {"X-Naada-Token": "test-token"}
IST = timezone(timedelta(hours=5, minutes=30))
now_ist = datetime.now(IST)
today = now_ist.strftime("%d %b %Y")
hhmm_ago = (now_ist - timedelta(hours=2)).strftime("%H%M")
old_day = (now_ist - timedelta(days=3)).strftime("%d %b %Y")


def rfc822(dt):
    return dt.astimezone(timezone.utc).strftime("%a, %d %b %Y %H:%M:%S GMT")


def rss(title, pub, url):
    return f"""<?xml version="1.0"?><rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
<channel><title>{title}</title><language>en</language>
<item><title>{title} latest</title><guid>{url}</guid><pubDate>{rfc822(pub)}</pubDate>
<itunes:duration>300</itunes:duration><enclosure url="{url}" type="audio/mpeg" length="1"/></item>
</channel></rss>""".encode()


CARDS = f"""<div class="card"><a class="play" href="https://newsonair.gov.in/wp-content/uploads/x/tel-new.mp3">Play</a>
<h3>Telugu Telugu {hhmm_ago}</h3><span>{today}</span></div>
<div class="card"><a class="play" href="https://newsonair.gov.in/wp-content/uploads/x/tel-old.mp3">Play</a>
<h3>Telugu Telugu 0705</h3><span>{old_day}</span></div>"""

TABLE = f"""<table><tr><th>RNU Name</th><th>Language</th><th>Time</th><th>Play</th><th>Date</th></tr>
<tr><td>Hyderabad</td><td>Telugu</td><td>18:00</td><td><a href="https://newsonair.gov.in/wp-content/uploads/x/hyd.mp3">x</a></td><td>{old_day}</td></tr>
<tr><td>Hyderabad</td><td>Telugu</td><td>{(now_ist - timedelta(hours=1)).strftime('%H:%M')}</td><td><a href="https://newsonair.gov.in/wp-content/uploads/x/hyd2.mp3">x</a></td><td>{today}</td></tr>
<tr><td>Chennai</td><td>Tamil</td><td>07:00</td><td><a href="https://newsonair.gov.in/wp-content/uploads/x/che.mp3">x</a></td><td>{old_day}</td></tr>
</table>"""

STATION = f"""<div><a href="https://newsonair.gov.in/wp-content/uploads/x/hyd-urdu.mp3">Play</a><h3>Hyderabad Urdu {(now_ist - timedelta(minutes=30)).strftime('%H%M')}</h3><span>{today}</span></div>
<div><a href="https://newsonair.gov.in/wp-content/uploads/x/hyd-tel.mp3">Play</a><h3>Hyderabad Telugu {(now_ist - timedelta(hours=1)).strftime('%H%M')}</h3><span>{today}</span></div>
<div><a href="https://newsonair.gov.in/wp-content/uploads/x/hyd-tel-old.mp3">Play</a><h3>Hyderabad Telugu 1310</h3><span>{old_day}</span></div>"""

# MPEG1 Layer III, 64 kbps (index 5), behind a small ID3 tag
MP3_64 = b"ID3\x03\x00\x00\x00\x00\x00\x02AB" + bytes([0xFF, 0xFB, 0x50, 0x00]) + b"\x00" * 64


class R:
    def __init__(self, content=b"", json_data=None, text="", status=200):
        self.content, self._j, self.text, self.status_code = content, json_data, text, status
        self.ok = status < 400

    def json(self): return self._j
    def raise_for_status(self):
        if self.status_code >= 400:
            import requests
            raise requests.HTTPError(response=self)
    def close(self): pass


def fake_get(url, params=None, headers=None, timeout=None, **kw):
    if "Range" in (headers or {}):
        return R(content=MP3_64)
    if url == "https://podcasts.files.bbci.co.uk/p02nq0gn.rss":
        return R(content=rss("Global News Podcast", datetime.now(timezone.utc) - timedelta(hours=3), "https://media.example.org/bbc.mp3"))
    if url == "https://feeds.npr.org/500005/podcast.xml":
        return R(content=rss("NPR News Now", datetime.now(timezone.utc) - timedelta(hours=20), "https://media.example.org/npr.mp3"))
    if url == briefing.ITUNES_LOOKUP:
        return R(json_data={"results": [{"feedUrl": "https://feeds.example.org/3things.xml"}]})
    if url == "https://feeds.example.org/3things.xml":
        return R(content=rss("3 Things", datetime.now(timezone.utc) - timedelta(hours=5), "https://media.example.org/3t.mp3"))
    if url.endswith("/bulletins-city/telugu/"):
        return R(text=CARDS)
    if url.endswith("/bulletins-category/regional-audio/"):
        return R(text=TABLE)
    if url.endswith("/bulletins-city/hyderabad/"):
        return R(text=STATION)
    if url.endswith("/bulletins-city/vijayawada/") or url.endswith("/bulletins-city/chennai/") or url.endswith("/bulletins-city/bengaluru/"):
        return R(status=404)
    if url.endswith("/bulletins-city/tamil/"):
        return R(status=404)
    if url.startswith(briefing.GNEWS):
        return R(content=GNEWS_XML)
    if url.startswith("https://earthquake.usgs.gov/"):
        return R(json_data=USGS_JSON)
    if url == pod.ITUNES_SEARCH:
        return R(json_data={"results": []})
    raise AssertionError("unexpected GET " + url)


def _rfc(h):
    return (datetime.now(timezone.utc) - timedelta(hours=h)).strftime("%a, %d %b %Y %H:%M:%S GMT")


GNEWS_XML = f"""<?xml version="1.0"?><rss><channel>
<item><title>Citizens Bank raises deposit rates - Reuters</title><link>https://n/1</link><pubDate>{_rfc(2)}</pubDate><source url="https://reuters.com">Reuters</source></item>
<item><title>Citizens Bank raises deposit rates again - Mint</title><link>https://n/2</link><pubDate>{_rfc(3)}</pubDate><source url="https://livemint.com">Mint</source></item>
<item><title>Citizens protest in town square - Local Times</title><link>https://n/3</link><pubDate>{_rfc(1)}</pubDate><source url="https://x">Local Times</source></item>
<item><title>Citizens Bank opens Hyderabad hub &amp; hires - ET</title><link>https://n/4</link><pubDate>{_rfc(5)}</pubDate><source url="https://et">ET</source></item>
<item><title>Citizens Bank Q2 results - Old News</title><link>https://n/5</link><pubDate>{_rfc(60)}</pubDate><source url="https://o">Old News</source></item>
</channel></rss>""".encode()

_now_ms = int(time.time() * 1000)
USGS_JSON = {"features": [
    {"id": "big", "properties": {"mag": 6.4, "place": "80 km S of Hualien City, Taiwan", "time": _now_ms - 3600_000, "tsunami": 1, "type": "earthquake"}},
    {"id": "near", "properties": {"mag": 4.9, "place": "30 km NNE of Kathmandu, Nepal", "time": _now_ms - 7200_000, "tsunami": 0, "type": "earthquake"}},
    {"id": "small", "properties": {"mag": 4.6, "place": "Fiji region", "time": _now_ms - 600_000, "tsunami": 0, "type": "earthquake"}},
    {"id": "old", "properties": {"mag": 7.0, "place": "Chile", "time": _now_ms - 3 * 86400_000, "tsunami": 0, "type": "earthquake"}},
]}


class Briefing(unittest.TestCase):
    def setUp(self):
        for name in ("_status_cache", "_feed_cache", "_page_cache", "_bitrate_cache"):
            setattr(briefing, name, pod._TTLCache())
        pod._https_hosts = pod._TTLCache()
        mock.patch.object(pod._session, "get", side_effect=fake_get).start()
        mock.patch.object(pod._session, "head", return_value=R()).start()
        self.c = naada.app.test_client()

    def tearDown(self):
        mock.patch.stopall()

    def test_mp3_bitrate(self):
        self.assertEqual(briefing.mp3_bitrate(MP3_64), 64)
        self.assertEqual(briefing.mp3_bitrate(bytes([0xFF, 0xFB, 0x90, 0x00])), 128)
        self.assertIsNone(briefing.mp3_bitrate(b"\x00\x00\x00 ftypM4A "))
        self.assertEqual((briefing.quality_label(128), briefing.quality_label(64), briefing.quality_label(32)),
                         ("high", "standard", "low"))

    def test_air_cards_pick_newest_and_time(self):
        items = briefing.parse_air_cards(CARDS)
        self.assertEqual(len(items), 2)
        newest = max(items, key=lambda i: i["published"])
        self.assertTrue(newest["url"].endswith("tel-new.mp3"))
        self.assertEqual(newest["time"], f"{hhmm_ago[:2]}:{hhmm_ago[2:]}")   # not the year

    def test_sources_live_status(self):
        j = self.c.get("/api/v1/pod/briefing/sources?lang=te", headers=H).get_json()
        st = {s["id"]: s for s in j["sources"]}
        self.assertEqual(st["bbc-global"]["status"], "ok")
        self.assertEqual(st["npr-now"]["status"], "stale")            # 20 h old, hourly show
        self.assertEqual(st["air-national-te"]["status"], "ok")
        self.assertEqual(st["air-hyderabad-te"]["status"], "ok")
        self.assertEqual(st["air-national-ta"]["status"] if "air-national-ta" in st else "absent", "absent")  # lang filter
        self.assertEqual(st["bbc-global"]["bitrate_kbps"], 64)
        self.assertEqual(st["bbc-global"]["quality"], "standard")
        self.assertIn("bbc-global", j["defaults"])
        self.assertTrue(all(s["scope"] in ("world", "national", "regional") for s in j["sources"]))

    def test_briefing_items_and_skips(self):
        j = self.c.get("/api/v1/pod/briefing?sources=bbc-global,air-national-te,npr-now,ie-3things,nope", headers=H).get_json()
        self.assertEqual([e["source_id"] for e in j["items"]], ["bbc-global", "air-national-te", "ie-3things"])
        self.assertEqual([s["id"] for s in j["skipped"]], ["npr-now"])
        air = j["items"][1]
        self.assertTrue(air["id"].startswith("pod:air"))
        self.assertTrue(air["url"].startswith("https://newsonair.gov.in/"))
        # resolvable by the stream endpoint like any episode
        self.assertEqual(self.c.get(f"/api/v1/stream/{air['id']}", headers=H).get_json()["url"], air["url"])

    def test_station_page_filters_language(self):
        st = briefing.check_source(briefing.BY_ID["air-hyderabad-te"])
        self.assertEqual(st["status"], "ok")
        self.assertTrue(st["episode"]["url"].endswith("hyd-tel.mp3"))    # Telugu, not the newer Urdu one

    def test_feeds_work_without_feedparser(self):
        with mock.patch.object(pod, "feedparser", None):
            st = briefing.check_source(briefing.BY_ID["bbc-global"])
        self.assertEqual(st["status"], "ok")
        self.assertEqual(st["episode"]["duration"], 300)

    def test_unavailable_source(self):
        st = briefing.check_source(briefing.BY_ID["air-national-ta"])
        self.assertEqual(st["status"], "unavailable")

    def test_topic_headlines(self):
        briefing._topic_cache = pod._TTLCache()
        d = self.c.get("/api/v1/pod/briefing/topic?q=Citizens Bank", headers=H).get_json()
        titles = [i["title"] for i in d["items"]]
        # Unrelated "citizens" story and the 2-day-old one are out; the near-duplicate is merged.
        self.assertEqual(titles, ["Citizens Bank raises deposit rates", "Citizens Bank opens Hyderabad hub & hires"])
        self.assertIn("From Reuters: Citizens Bank raises deposit rates.", d["script"])
        since = int(time.time())
        self.assertEqual(self.c.get(f"/api/v1/pod/briefing/topic?q=Citizens Bank&since={since}", headers=H).get_json()["script"], "")

    def test_quakes(self):
        briefing._topic_cache = pod._TTLCache()
        d = self.c.get("/api/v1/pod/briefing/quakes?min=6&near=Nepal,India", headers=H).get_json()
        self.assertEqual([q["id"] for q in d["items"]], ["near", "big"])
        self.assertIn("tsunami", d["script"])
        self.assertIn("US Geological Survey", d["script"])
        d = self.c.get("/api/v1/pod/briefing/quakes?min=6", headers=H).get_json()
        self.assertEqual([q["id"] for q in d["items"]], ["big"])

    def test_requires_sources(self):
        self.assertEqual(self.c.get("/api/v1/pod/briefing", headers=H).status_code, 400)


if __name__ == "__main__":
    unittest.main(verbosity=1)
