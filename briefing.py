"""
Daily briefing — today's news bulletins from credible, free publishers,
played through the podcast pipeline (pod.py).

Sources are a curated catalogue (world / national / regional). Every source
is checked live: only bulletins published recently are offered, so a
briefing never plays yesterday's news as if it were today's. Each bulletin's
real MP3 bitrate is read from the file itself, so the quality label is
measured, not guessed.

Source kinds:
  feed    a known RSS feed URL
  itunes  an Apple Podcasts id → feedUrl via the free iTunes Lookup API
  search  an iTunes search term (+ author check) → feedUrl
  air     All India Radio (newsonair.gov.in). AIR publishes bulletins as MP3s
          on web pages, not RSS, so we read those pages. If AIR changes its
          site, these sources show as "unavailable" instead of breaking.

Routes (under /api/pod, aliased under /api/v1/pod):
  GET /api/pod/briefing/sources[?lang=te]   catalogue with live status
  GET /api/pod/briefing?sources=a,b,c       latest fresh bulletin per source
"""

import calendar
import re
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone

import requests
from flask import jsonify, request

import pod

IST = timezone(timedelta(hours=5, minutes=30))
AIR_BASE = "https://newsonair.gov.in"
ITUNES_LOOKUP = "https://itunes.apple.com/lookup"

STATUS_TTL = 30 * 60        # how long a source's live check is trusted
FEED_RESOLVE_TTL = 24 * 3600
BITRATE_TTL = 7 * 24 * 3600

# name, publisher, scope, language, kind, how-to-find, freshness window (hours)
CATALOGUE = [
    # ── World ──
    dict(id="bbc-global", name="Global News Podcast", publisher="BBC World Service", scope="world",
         lang="en", kind="feed", feed="https://podcasts.files.bbci.co.uk/p02nq0gn.rss", fresh_h=30,
         cadence="Twice a day (daily at weekends)"),
    dict(id="npr-now", name="NPR News Now", publisher="NPR", scope="world",
         lang="en", kind="feed", feed="https://feeds.npr.org/500005/podcast.xml", fresh_h=6,
         cadence="Every hour, 5 minutes"),
    # ── National (India) ──
    dict(id="air-national-te", name="National News in Telugu", publisher="All India Radio", scope="national",
         lang="te", kind="air", air_page="/bulletins-city/telugu/", fresh_h=24,
         cadence="Four bulletins a day"),
    dict(id="air-national-ta", name="National News in Tamil", publisher="All India Radio", scope="national",
         lang="ta", kind="air", air_page="/bulletins-city/tamil/", fresh_h=24, cadence="Daily bulletins"),
    dict(id="ie-3things", name="3 Things", publisher="The Indian Express", scope="national",
         lang="en", kind="itunes", itunes_id="1406730235", fresh_h=36, cadence="Weekdays"),
    dict(id="bbc-hindi-dinbhar", name="दिनभर (Dinbhar)", publisher="BBC Hindi", scope="national",
         lang="hi", kind="search", term="Dinbhar BBC Hindi", author="BBC", fresh_h=36, cadence="Weekday evenings"),
    dict(id="aajtak-dinbhar", name="Din Bhar", publisher="Aaj Tak Radio", scope="national",
         lang="hi", kind="itunes", itunes_id="1527546926", fresh_h=36, cadence="Weekday evenings"),
    # ── Regional (AIR regional news units) ──
    dict(id="air-hyderabad-te", name="Regional News · Hyderabad", publisher="All India Radio", scope="regional",
         lang="te", kind="air", air_page="/bulletins-city/hyderabad/", air_lang="telugu", fresh_h=24,
         cadence="Daily"),
    dict(id="air-vijayawada-te", name="Regional News · Vijayawada", publisher="All India Radio", scope="regional",
         lang="te", kind="air", air_page="/bulletins-city/vijayawada/", air_lang="telugu", fresh_h=24,
         cadence="Daily"),
    dict(id="air-chennai-ta", name="Regional News · Chennai", publisher="All India Radio", scope="regional",
         lang="ta", kind="air", air_page="/bulletins-city/chennai/", air_lang="tamil", fresh_h=24,
         cadence="Daily"),
    dict(id="air-bengaluru-kn", name="Regional News · Bengaluru", publisher="All India Radio", scope="regional",
         lang="kn", kind="air", air_page="/bulletins-city/bengaluru/", air_lang="kannada",
         fresh_h=24, cadence="Daily"),
]
BY_ID = {s["id"]: s for s in CATALOGUE}

_status_cache = pod._TTLCache(200)
_feed_cache = pod._TTLCache(200)
_page_cache = pod._TTLCache(20)
_bitrate_cache = pod._TTLCache(2000)


# ── Measured audio quality ──────────────────────────────────────────────────
_MPEG1_L3 = [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0]
_MPEG2_L3 = [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0]


def mp3_bitrate(head: bytes):
    """Bitrate (kbps) from the first MPEG audio frame, skipping an ID3v2 tag.
    Returns None if it isn't MP3 (e.g. AAC/M4A) or can't be read."""
    i = 0
    if head[:3] == b"ID3" and len(head) >= 10:
        size = (head[6] & 0x7F) << 21 | (head[7] & 0x7F) << 14 | (head[8] & 0x7F) << 7 | (head[9] & 0x7F)
        i = 10 + size
    while i + 4 <= len(head):
        if head[i] == 0xFF and (head[i + 1] & 0xE0) == 0xE0:
            version = (head[i + 1] >> 3) & 0x03      # 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5
            layer = (head[i + 1] >> 1) & 0x03        # 1 = Layer III
            idx = (head[i + 2] >> 4) & 0x0F
            if layer == 1 and version != 1 and 0 < idx < 15:
                return (_MPEG1_L3 if version == 3 else _MPEG2_L3)[idx]
        i += 1
    return None


def probe_bitrate(url):
    if not url:
        return None
    hit = _bitrate_cache.get(url)
    if hit is not None:
        return hit or None
    kbps = None
    try:
        r = pod._session.get(url, headers={"Range": "bytes=0-65535"}, timeout=8, stream=True)
        head = r.raw.read(65536, decode_content=True) if hasattr(r, "raw") and r.raw else r.content[:65536]
        r.close()
        kbps = mp3_bitrate(head or b"")
    except requests.RequestException:
        kbps = None
    _bitrate_cache.put(url, kbps or 0, BITRATE_TTL)
    return kbps


def quality_label(kbps):
    if not kbps:
        return "unknown"
    return "high" if kbps >= 96 else "standard" if kbps >= 48 else "low"


# ── Feed sources ────────────────────────────────────────────────────────────
def _resolve_feed(src):
    if src["kind"] == "feed":
        return src["feed"]
    hit = _feed_cache.get(src["id"])
    if hit:
        return hit
    feed = ""
    if src["kind"] == "itunes":
        r = pod._session.get(ITUNES_LOOKUP, params={"id": src["itunes_id"], "entity": "podcast"}, timeout=pod.TIMEOUT)
        r.raise_for_status()
        feed = next((x.get("feedUrl") for x in r.json().get("results") or [] if x.get("feedUrl")), "")
    elif src["kind"] == "search":
        r = pod._session.get(pod.ITUNES_SEARCH, params={"media": "podcast", "term": src["term"], "limit": 10, "country": "IN"},
                             timeout=pod.TIMEOUT)
        r.raise_for_status()
        want = src.get("author", "").lower()
        feed = next((x.get("feedUrl") for x in r.json().get("results") or []
                     if x.get("feedUrl") and want in (x.get("artistName", "") + x.get("collectionName", "")).lower()), "")
    if feed:
        _feed_cache.put(src["id"], feed, FEED_RESOLVE_TTL)
    return feed


def _latest_from_feed(src):
    feed = _resolve_feed(src)
    if not feed:
        raise LookupError("feed_not_found")
    _show, eps = pod._rss_episodes(feed)
    eps = [e for e in eps if e["playable"]]
    if not eps:
        raise LookupError("no_playable_episodes")
    return max(eps, key=lambda e: e["published"])


# ── All India Radio ─────────────────────────────────────────────────────────
_MP3_RE = re.compile(r"""(?:href|src|data-src|data-audio)\s*=\s*["']([^"']+?\.mp3)["']""", re.I)
_DATE_RE = re.compile(r"\b(\d{1,2})\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+(\d{4})\b", re.I)
_TIME_RE = re.compile(r"\b([01]\d|2[0-3]):?([0-5]\d)\b")
_TAGS = re.compile(r"<[^>]+>")


def _air_page(path):
    hit = _page_cache.get(path)
    if hit is not None:
        return hit
    r = pod._session.get(AIR_BASE + path, timeout=pod.TIMEOUT)
    r.raise_for_status()
    _page_cache.put(path, r.text, 10 * 60)
    return r.text


def _ist_ts(day, mon, year, hh, mm):
    dt = datetime.strptime(f"{day} {mon[:3].title()} {year} {hh}:{mm}", "%d %b %Y %H:%M").replace(tzinfo=IST)
    return int(dt.timestamp())


def parse_air_cards(html, language=""):
    """bulletins-city pages: each bulletin is a card with an MP3 link, a
    heading ending in the time (e.g. "Telugu Telugu 1230") and a date."""
    out = []
    matches = list(_MP3_RE.finditer(html))
    for n, m in enumerate(matches):
        end = matches[n + 1].start() if n + 1 < len(matches) else min(len(html), m.end() + 1500)
        chunk = _TAGS.sub(" ", html[m.end():end])
        d = _DATE_RE.search(chunk)
        if not d:
            continue
        # The time ("1230") sits before the date; searching after it would
        # misread the year ("2026") as 20:26.
        head = chunk[:d.start()]
        # Station pages mix languages ("Hyderabad Telugu 1310", "Hyderabad Urdu 1750").
        if language and language not in head.lower():
            continue
        t = _TIME_RE.search(head)
        hh, mm = (t.group(1), t.group(2)) if t else ("00", "00")
        out.append({"url": pod.https_url(m.group(1) if m.group(1).startswith("http") else AIR_BASE + m.group(1))[0],
                    "published": _ist_ts(d.group(1), d.group(2), d.group(3), hh, mm),
                    "time": f"{hh}:{mm}", "rnu": "", "language": ""})
    return out


def parse_air_table(html):
    """regional-audio page: rows of RNU | Language | Time | Play (MP3) | Date."""
    out = []
    for row in re.split(r"<tr[\s>]", html, flags=re.I)[1:]:
        row = row.split("</tr>")[0]
        mp3 = _MP3_RE.search(row) or re.search(r"(https?://[^\s\"'<>]+?\.mp3)", row, re.I)
        if not mp3:
            continue
        cells = [_TAGS.sub(" ", c).strip() for c in re.split(r"<t[dh][^>]*>", row, flags=re.I)[1:]]
        cells = [re.sub(r"\s+", " ", c) for c in cells]
        text = " | ".join(cells)
        d, t = _DATE_RE.search(text), _TIME_RE.search(" ".join(cells[2:3]) or text)
        if not d:
            continue
        hh, mm = (t.group(1), t.group(2)) if t else ("00", "00")
        url = mp3.group(1)
        out.append({"url": pod.https_url(url if url.startswith("http") else AIR_BASE + url)[0],
                    "published": _ist_ts(d.group(1), d.group(2), d.group(3), hh, mm),
                    "time": f"{hh}:{mm}",
                    "rnu": cells[0] if cells else "", "language": cells[1] if len(cells) > 1 else ""})
    return out


def _latest_from_air(src):
    html = _air_page(src["air_page"])
    items = parse_air_table(html) if "rnu" in src else parse_air_cards(html, src.get("air_lang", ""))
    if "rnu" in src:
        rnu = re.compile(src["rnu"], re.I)
        items = [i for i in items if rnu.search(i["rnu"]) and src["air_lang"] in i["language"].lower()]
    if not items:
        raise LookupError("no_bulletins_found")
    b = max(items, key=lambda i: i["published"])
    when = datetime.fromtimestamp(b["published"], IST).strftime("%d %b, %H:%M IST")
    return pod.episode_dict(
        ep_key=pod._sha(b["url"]), feed_key=f"air{pod._sha(src['id'], 6)}",
        title=f"{src['name']} — {when}", show_title=f"{src['publisher']} · {src['name']}",
        author=src["publisher"], image="", duration=0, enclosure=b["url"], enclosure_type="audio/mpeg",
        published=b["published"], language=src["lang"], description=f"{src['publisher']} news bulletin, {when}.",
    )


# ── Checking a source ───────────────────────────────────────────────────────
def check_source(src, probe=True):
    """Live status of one source: its newest bulletin and whether it's fresh."""
    hit = _status_cache.get(src["id"])
    if hit is not None:
        return hit
    st = {k: src[k] for k in ("id", "name", "publisher", "scope", "lang", "cadence")}
    try:
        ep = _latest_from_air(src) if src["kind"] == "air" else _latest_from_feed(src)
        age_h = (time.time() - ep["published"]) / 3600 if ep["published"] else 9999
        kbps = probe_bitrate(ep["url"]) if probe else None
        ep["bitrate_kbps"] = kbps
        ep["quality"] = quality_label(kbps)
        ep["source_id"] = src["id"]
        st.update(status="ok" if age_h <= src["fresh_h"] else "stale",
                  latest_at=ep["published"], age_hours=round(age_h, 1),
                  bitrate_kbps=kbps, quality=quality_label(kbps), episode=ep)
    except (requests.RequestException, LookupError, ValueError, RuntimeError) as e:
        pod._log_warn(f"briefing source {src['id']} unavailable: {e}")
        st.update(status="unavailable", reason=str(e)[:80] or e.__class__.__name__)
    _status_cache.put(src["id"], st, STATUS_TTL if st["status"] != "unavailable" else 5 * 60)
    return st


def _check_many(srcs):
    with ThreadPoolExecutor(max_workers=6) as ex:
        return list(ex.map(check_source, srcs))


# ── Routes ──────────────────────────────────────────────────────────────────
@pod.bp.route("/briefing/sources")
def briefing_sources():
    lang = request.args.get("lang", "").strip().lower()
    srcs = [s for s in CATALOGUE if not lang or s["lang"] in (lang, "en")]
    out = []
    for st in _check_many(srcs):
        st = dict(st)
        st.pop("episode", None)
        out.append(st)
    order = {"world": 0, "national": 1, "regional": 2}
    out.sort(key=lambda s: (order.get(s["scope"], 3), s["status"] != "ok"))
    defaults = [s["id"] for s in out if s["status"] == "ok" and (s["scope"] == "world" or s["lang"] == lang)][:3]
    return jsonify({"sources": out, "defaults": defaults})


@pod.bp.route("/briefing")
def briefing():
    ids = [i for i in request.args.get("sources", "").split(",") if i in BY_ID][:8]
    if not ids:
        return jsonify({"error": "no_sources"}), 400
    items, skipped = [], []
    for st in _check_many([BY_ID[i] for i in ids]):
        if st["status"] == "ok":
            items.append(st["episode"])
        else:
            skipped.append({"id": st["id"], "name": st["name"], "reason": st["status"]})
    return jsonify({"items": items, "skipped": skipped,
                    "total_seconds": sum(e.get("duration") or 0 for e in items)})


def register_briefing():
    """Routes attach to pod.bp, so just importing this module adds them.
    Call before pod.register_pod() registers the blueprint."""
    return True
