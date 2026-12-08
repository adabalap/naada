"""
Naada podcasts — search shows, list episodes, play them through the same
pipeline as songs.

Sources (all free):
  1. Podcast Index API (primary)  — needs a key + secret (config.json / env)
  2. iTunes Search API (fallback) — no key; we use the feedUrl it returns
  3. Any RSS feed URL (paste-a-feed) — parsed with feedparser

Routes (registered under /api/pod, and aliased under /api/v1/pod by api_v1):
  GET /api/pod/search?q=…&lang=te       shows
  GET /api/pod/trending?lang=te         popular shows (Podcast Index only)
  GET /api/pod/episodes?feed_id=…       episodes for a Podcast Index feed
  GET /api/pod/episodes?feed_url=…      episodes for any RSS feed
  GET /api/pod/health                   which sources are configured/working

Episodes use the same dict shape as norm() in app.py (id, title, artist,
album, image, duration, url, language, year, …) plus a few podcast fields
(kind, published, description, show_id, feed_url). Every id starts with
"pod:" so clients can route on it, like "yt:".

Audio is NOT proxied: enclosures are plain MP3/M4A on CDNs, and ExoPlayer
streams them directly (following redirects). URLs are forced to https; a
host that can't serve https is flagged (playable=false) rather than passed
through as http, because Android blocks cleartext and the PWA would hit
mixed-content errors on the Cloudflare HTTPS origin.
"""

import calendar
import hashlib
import html
import os
import re
import threading
import time
import urllib.parse
from collections import OrderedDict

import requests
from flask import Blueprint, jsonify, request

try:
    import feedparser          # pure Python (plus sgmllib3k, also pure Python)
except ImportError:            # pragma: no cover — health check reports it
    feedparser = None

bp = Blueprint("pod", __name__, url_prefix="/api/pod")

PI_BASE = "https://api.podcastindex.org/api/1.0"
ITUNES_SEARCH = "https://itunes.apple.com/search"
USER_AGENT = "Naada/47 (+https://github.com/adabalap/naada)"
TIMEOUT = 12

SEARCH_TTL = 10 * 60
EPISODES_TTL = 15 * 60
TRENDING_TTL = 30 * 60
HTTPS_CHECK_TTL = 24 * 3600
MAX_EPISODES = 200

# Languages the app offers as filters → codes feeds use ("te", "te-IN", "Telugu"…)
LANG_CODES = {
    "te": ("te", "telugu"),
    "hi": ("hi", "hindi"),
    "ta": ("ta", "tamil"),
    "kn": ("kn", "kannada"),
    "ml": ("ml", "malayalam"),
    "en": ("en", "english"),
}

_cfg = {}          # injected: config dict (podcastindex_key / podcastindex_secret)
_log = None
_session = requests.Session()
_session.headers["User-Agent"] = USER_AGENT


# ── Small TTL cache (thread-safe; gunicorn runs requests on threads) ─────────
class _TTLCache:
    def __init__(self, max_items=500):
        self._d = OrderedDict()
        self._lock = threading.Lock()
        self._max = max_items

    def get(self, key):
        with self._lock:
            hit = self._d.get(key)
            if not hit:
                return None
            exp, val = hit
            if exp < time.time():
                self._d.pop(key, None)
                return None
            self._d.move_to_end(key)
            return val

    def put(self, key, val, ttl):
        with self._lock:
            self._d[key] = (time.time() + ttl, val)
            self._d.move_to_end(key)
            while len(self._d) > self._max:
                self._d.popitem(last=False)


_search_cache = _TTLCache()
_episode_cache = _TTLCache(300)
_https_hosts = _TTLCache(2000)
# Every episode we've returned, by id, so /api/v1/stream/pod:… can resolve it.
_episodes_by_id = _TTLCache(20000)


def _log_warn(msg):
    if _log:
        _log.warning(msg)


# ── https enforcement ───────────────────────────────────────────────────────
def _host_has_https(host):
    """Does this host answer over https? Checked once a day per host."""
    cached = _https_hosts.get(host)
    if cached is not None:
        return cached
    ok = False
    try:
        r = _session.head(f"https://{host}/", timeout=5, allow_redirects=True)
        ok = r.status_code < 500
    except requests.RequestException:
        ok = False
    _https_hosts.put(host, ok, HTTPS_CHECK_TTL)
    return ok


def https_url(url, verify=False):
    """Return (https_url, ok). http:// is upgraded; with verify=True the host
    is probed and ok=False means it has no working https (caller flags it)."""
    url = (url or "").strip()
    if not url:
        return "", True
    if url.startswith("//"):
        url = "https:" + url
    if url.startswith("https://"):
        return url, True
    if not url.startswith("http://"):
        return "", False
    up = "https://" + url[len("http://"):]
    if not verify:
        return up, True
    host = urllib.parse.urlsplit(up).hostname or ""
    return up, _host_has_https(host)


# ── Helpers ─────────────────────────────────────────────────────────────────
_TAG_RE = re.compile(r"<[^>]+>")


def _text(s, limit=600):
    """Strip HTML from show notes and keep a readable excerpt."""
    s = html.unescape(_TAG_RE.sub(" ", str(s or "")))
    s = re.sub(r"\s+", " ", s).strip()
    return s[:limit] + ("…" if len(s) > limit else "")


def _sha(s, n=12):
    return hashlib.sha1(str(s).encode("utf-8", "ignore")).hexdigest()[:n]


def _feed_key(feed_id=None, feed_url=None):
    return f"pi{feed_id}" if feed_id else f"u{_sha(feed_url)}"


def _lang_ok(lang_value, want):
    """Does a feed's language ("te", "te-IN", "Telugu") match the filter?"""
    if not want:
        return True
    codes = LANG_CODES.get(want, (want,))
    v = str(lang_value or "").strip().lower()
    return any(v == c or v.startswith(c + "-") or v.startswith(c + "_") for c in codes)


def _parse_duration(v):
    """Durations arrive as seconds, "HH:MM:SS", "MM:SS" or junk."""
    if v is None:
        return 0
    if isinstance(v, (int, float)):
        return max(0, int(v))
    s = str(v).strip()
    if s.isdigit():
        return int(s)
    try:
        parts = [int(float(p)) for p in s.split(":")]
    except ValueError:
        return 0
    total = 0
    for p in parts:
        total = total * 60 + p
    return total


def _year(ts):
    try:
        return time.strftime("%Y", time.gmtime(int(ts))) if ts else ""
    except (TypeError, ValueError, OverflowError):
        return ""


def episode_dict(*, ep_key, feed_key, title, show_title, author, image, duration,
                 enclosure, enclosure_type, published, language, description,
                 feed_id=None, feed_url=""):
    """One episode in norm() shape (plus podcast fields)."""
    url, ok = https_url(enclosure, verify=True)
    img, _ = https_url(image)
    ep = {
        "id": f"pod:{feed_key}:{ep_key}",
        "title": _text(title, 200) or "Untitled episode",
        "artist": _text(author, 120) or _text(show_title, 120),
        "album": _text(show_title, 200),
        "album_id": "",
        "image": img,
        "duration": _parse_duration(duration),
        "url": url if ok else "",
        "language": str(language or ""),
        "year": _year(published),
        "has_lyrics": False,
        "lyrics_id": "",
        "label": "",
        "explicit": False,
        # podcast extras
        "kind": "podcast",
        "published": int(published or 0),
        "description": _text(description),
        "show_id": f"pod:show:{feed_key}",
        "feed_id": str(feed_id or ""),
        "feed_url": feed_url or "",
        "mime": enclosure_type or "",
        "playable": bool(url and ok),
    }
    if not ok:
        ep["warning"] = "no_https"     # host can't serve https: flagged, not passed as http
        _log_warn(f"pod: enclosure host has no https: {enclosure}")
    _episodes_by_id.put(ep["id"], ep, 7 * 24 * 3600)
    return ep


def lookup_episode(episode_id):
    """For /api/v1/stream/<id>: the episode dict (with url) if we know it."""
    return _episodes_by_id.get(episode_id)


# ── Podcast Index ───────────────────────────────────────────────────────────
def _pi_keys():
    """config.json first, then environment — same convention as the Gemini key."""
    key = _cfg.get("podcastindex_key") or os.environ.get("PODCASTINDEX_KEY", "")
    secret = _cfg.get("podcastindex_secret") or os.environ.get("PODCASTINDEX_SECRET", "")
    return str(key).strip(), str(secret).strip()


def pi_configured():
    k, s = _pi_keys()
    return bool(k and s)


def pi_headers(now=None):
    """Podcast Index auth: Authorization = sha1(key + secret + unix_time)."""
    key, secret = _pi_keys()
    date = str(int(now if now is not None else time.time()))
    return {
        "User-Agent": USER_AGENT,
        "X-Auth-Key": key,
        "X-Auth-Date": date,
        "Authorization": hashlib.sha1((key + secret + date).encode()).hexdigest(),
    }


def _pi_get(path, params):
    r = _session.get(PI_BASE + path, params=params, headers=pi_headers(), timeout=TIMEOUT)
    r.raise_for_status()
    return r.json()


def _show_from_pi(f):
    img, _ = https_url(f.get("artwork") or f.get("image"))
    return {
        "id": f"pod:show:{_feed_key(feed_id=f.get('id'))}",
        "title": _text(f.get("title"), 200),
        "author": _text(f.get("author") or f.get("ownerName"), 120),
        "image": img,
        "language": str(f.get("language") or ""),
        "description": _text(f.get("description"), 400),
        "episode_count": int(f.get("episodeCount") or 0),
        "categories": [str(c) for c in (f.get("categories") or {}).values()][:4]
        if isinstance(f.get("categories"), dict) else [],
        "feed_id": str(f.get("id") or ""),
        "feed_url": f.get("url") or f.get("originalUrl") or "",
        "source": "podcastindex",
    }


def _pi_search(q, lang, limit):
    d = _pi_get("/search/byterm", {"q": q, "max": 60})
    shows = [_show_from_pi(f) for f in d.get("feeds") or [] if not f.get("dead")]
    if lang:
        shows = [s for s in shows if _lang_ok(s["language"], lang)]
    return shows[:limit]


def _pi_episodes(feed_id):
    d = _pi_get("/episodes/byfeedid", {"id": feed_id, "max": MAX_EPISODES})
    items = d.get("items") or []
    feed_key = _feed_key(feed_id=feed_id)
    show = None
    try:
        info = _pi_get("/podcasts/byfeedid", {"id": feed_id}).get("feed") or {}
        if info:
            show = _show_from_pi(info)
    except requests.RequestException:
        pass
    eps = []
    for it in items:
        if not it.get("enclosureUrl"):
            continue
        eps.append(episode_dict(
            ep_key=str(it.get("id") or _sha(it.get("guid") or it.get("enclosureUrl"))),
            feed_key=feed_key,
            title=it.get("title"),
            show_title=(show or {}).get("title") or it.get("feedTitle") or "",
            author=(show or {}).get("author") or "",
            image=it.get("image") or it.get("feedImage") or (show or {}).get("image"),
            duration=it.get("duration"),
            enclosure=it.get("enclosureUrl"),
            enclosure_type=it.get("enclosureType"),
            published=it.get("datePublished"),
            language=it.get("feedLanguage") or (show or {}).get("language"),
            description=it.get("description"),
            feed_id=feed_id,
            feed_url=(show or {}).get("feed_url", ""),
        ))
    return show, eps


# ── iTunes (fallback search) ────────────────────────────────────────────────
def _itunes_search(q, limit):
    r = _session.get(ITUNES_SEARCH, params={"media": "podcast", "term": q, "limit": 40, "country": "IN"},
                     timeout=TIMEOUT)
    r.raise_for_status()
    shows = []
    for x in r.json().get("results") or []:
        feed = x.get("feedUrl")
        if not feed:
            continue
        img, _ = https_url(x.get("artworkUrl600") or x.get("artworkUrl100"))
        shows.append({
            "id": f"pod:show:{_feed_key(feed_url=feed)}",
            "title": _text(x.get("collectionName"), 200),
            "author": _text(x.get("artistName"), 120),
            "image": img,
            "language": "",                     # iTunes doesn't say
            "description": "",
            "episode_count": int(x.get("trackCount") or 0),
            "categories": [g for g in (x.get("genres") or []) if g != "Podcasts"][:4],
            "feed_id": "",
            "feed_url": feed,
            "source": "itunes",
        })
    return shows[:limit]


# ── RSS (paste-a-feed, and iTunes results) ──────────────────────────────────
# Feeds are parsed into one simple shape, by feedparser when it's installed
# and by a small standard-library parser when it isn't — so a missed
# `pip install` can't silently break podcasts and the daily briefing.
_ITUNES_NS = "{http://www.itunes.com/dtds/podcast-1.0.dtd}"


def _parse_with_feedparser(content):
    parsed = feedparser.parse(content)
    if parsed.bozo and not parsed.entries:
        raise ValueError("not a podcast feed")
    f = parsed.feed
    img_obj = f.get("image") or {}
    feed = {
        "title": f.get("title"), "language": f.get("language"),
        "author": f.get("author") or f.get("itunes_author"),
        "image": img_obj.get("href", "") if hasattr(img_obj, "get") else "",
        "description": f.get("subtitle") or f.get("summary") or f.get("description"),
        "categories": [t.get("term") for t in (f.get("tags") or []) if t.get("term")][:4],
    }
    entries = []
    for e in parsed.entries:
        enc = next((l for l in (e.get("links") or []) if l.get("rel") == "enclosure"), None) \
            or (e.get("enclosures") or [None])[0]
        ep_img_obj = e.get("image") or {}
        entries.append({
            "title": e.get("title"), "guid": e.get("id") or e.get("guid"),
            "enclosure": (enc or {}).get("href"), "type": (enc or {}).get("type"),
            "published": int(calendar.timegm(e.published_parsed)) if e.get("published_parsed") else 0,
            "duration": e.get("itunes_duration"), "description": e.get("summary") or e.get("description"),
            "author": e.get("author"),
            "image": ep_img_obj.get("href") if hasattr(ep_img_obj, "get") else None,
        })
    return feed, entries


def _parse_with_stdlib(content):
    import xml.etree.ElementTree as ET
    from email.utils import parsedate_to_datetime
    try:
        root = ET.fromstring(content)
    except ET.ParseError as e:
        raise ValueError("not a podcast feed") from e
    ch = root.find("channel")
    if ch is None:
        raise ValueError("not a podcast feed")

    def t(el, tag):
        x = el.find(tag)
        return (x.text or "").strip() if x is not None and x.text else ""

    def itunes_img(el):
        x = el.find(_ITUNES_NS + "image")
        return x.get("href", "") if x is not None else ""

    feed = {
        "title": t(ch, "title"), "language": t(ch, "language"),
        "author": t(ch, _ITUNES_NS + "author"),
        "image": itunes_img(ch) or t(ch, "image/url"),
        "description": t(ch, _ITUNES_NS + "subtitle") or t(ch, "description"),
        "categories": [c.get("text") for c in ch.findall(_ITUNES_NS + "category") if c.get("text")][:4],
    }
    entries = []
    for it in ch.findall("item"):
        enc = it.find("enclosure")
        published = 0
        if t(it, "pubDate"):
            try:
                published = int(parsedate_to_datetime(t(it, "pubDate")).timestamp())
            except (TypeError, ValueError):
                published = 0
        entries.append({
            "title": t(it, "title"), "guid": t(it, "guid"),
            "enclosure": enc.get("url") if enc is not None else None,
            "type": enc.get("type") if enc is not None else None,
            "published": published, "duration": t(it, _ITUNES_NS + "duration"),
            "description": t(it, "description") or t(it, _ITUNES_NS + "summary"),
            "author": t(it, _ITUNES_NS + "author"), "image": itunes_img(it) or None,
        })
    return feed, entries


def _rss_episodes(feed_url):
    url, _ = https_url(feed_url)
    r = _session.get(url or feed_url, timeout=TIMEOUT)
    if r.status_code >= 400 and feed_url.startswith("http://"):
        r = _session.get(feed_url, timeout=TIMEOUT)   # fetching the FEED server-side over http is fine
    r.raise_for_status()
    f, entries = (_parse_with_feedparser if feedparser is not None else _parse_with_stdlib)(r.content)
    feed_key = _feed_key(feed_url=feed_url)
    image = f.get("image") or ""
    img, _ = https_url(image)
    show = {
        "id": f"pod:show:{feed_key}",
        "title": _text(f.get("title"), 200),
        "author": _text(f.get("author"), 120),
        "image": img,
        "language": str(f.get("language") or ""),
        "description": _text(f.get("description"), 400),
        "episode_count": len(entries),
        "categories": f.get("categories") or [],
        "feed_id": "",
        "feed_url": feed_url,
        "source": "rss",
    }
    eps = []
    for e in entries[:MAX_EPISODES]:
        if not e.get("enclosure"):
            continue
        eps.append(episode_dict(
            ep_key=_sha(e.get("guid") or e["enclosure"]),
            feed_key=feed_key,
            title=e.get("title"),
            show_title=show["title"],
            author=e.get("author") or show["author"],
            image=e.get("image") or image,
            duration=e.get("duration"),
            enclosure=e["enclosure"],
            enclosure_type=e.get("type"),
            published=e.get("published") or 0,
            language=show["language"],
            description=e.get("description"),
            feed_url=feed_url,
        ))
    return show, eps


# ── Routes ──────────────────────────────────────────────────────────────────
def _bad(msg, code=400):
    return jsonify({"error": msg}), code


@bp.route("/search")
def search():
    q = request.args.get("q", "").strip()
    lang = request.args.get("lang", "").strip().lower()
    limit = min(max(request.args.get("limit", 30, type=int), 1), 60)
    if len(q) < 2:
        return _bad("query_too_short")
    key = f"s|{q.lower()}|{lang}|{limit}"
    hit = _search_cache.get(key)
    if hit is not None:
        return jsonify({**hit, "cached": True})

    shows, source, errors = [], "", []
    if pi_configured():
        try:
            shows, source = _pi_search(q, lang, limit), "podcastindex"
        except (requests.RequestException, ValueError) as e:
            errors.append(f"podcastindex: {e.__class__.__name__}")
            _log_warn(f"pod search podcastindex failed: {e}")
    if not shows and not (lang and source == "podcastindex"):
        # iTunes has no language data, so with a language filter it only fills
        # in when Podcast Index isn't available at all.
        try:
            shows, source = _itunes_search(q, limit), "itunes"
        except (requests.RequestException, ValueError) as e:
            errors.append(f"itunes: {e.__class__.__name__}")
            _log_warn(f"pod search itunes failed: {e}")
    if not shows and errors:
        return jsonify({"shows": [], "source": "", "error": "upstream_unavailable", "details": errors}), 502
    out = {"shows": shows, "source": source, "lang_filtered": bool(lang and source == "podcastindex")}
    _search_cache.put(key, out, SEARCH_TTL)
    return jsonify(out)


@bp.route("/trending")
def trending():
    lang = request.args.get("lang", "").strip().lower()
    if not pi_configured():
        return jsonify({"shows": [], "error": "podcastindex_not_configured"})
    key = f"t|{lang}"
    hit = _search_cache.get(key)
    if hit is not None:
        return jsonify(hit)
    try:
        params = {"max": 40}
        if lang:
            params["lang"] = ",".join(LANG_CODES.get(lang, (lang,))[:1])
        d = _pi_get("/podcasts/trending", params)
    except (requests.RequestException, ValueError) as e:
        _log_warn(f"pod trending failed: {e}")
        return jsonify({"shows": [], "error": "upstream_unavailable"}), 502
    shows = []
    for f in d.get("feeds") or []:
        s = _show_from_pi(f)
        s["language"] = s["language"] or str(f.get("language") or "")
        shows.append(s)
    out = {"shows": shows, "source": "podcastindex"}
    _search_cache.put(key, out, TRENDING_TTL)
    return jsonify(out)


@bp.route("/episodes")
def episodes():
    feed_id = request.args.get("feed_id", "").strip()
    feed_url = request.args.get("feed_url", "").strip()
    if not feed_id and not feed_url:
        return _bad("feed_id_or_feed_url_required")
    if feed_url and not re.match(r"^https?://", feed_url, re.I):
        return _bad("feed_url_must_be_http_or_https")
    key = f"e|{feed_id}|{feed_url}"
    hit = _episode_cache.get(key)
    if hit is not None:
        # Re-register ids (the id index may have been trimmed since).
        for ep in hit["episodes"]:
            _episodes_by_id.put(ep["id"], ep, 7 * 24 * 3600)
        return jsonify({**hit, "cached": True})
    try:
        if feed_id and pi_configured():
            show, eps = _pi_episodes(feed_id)
            if not eps and feed_url:
                show, eps = _rss_episodes(feed_url)
        elif feed_url:
            show, eps = _rss_episodes(feed_url)
        else:
            return _bad("podcastindex_not_configured", 503)
    except ValueError:
        return _bad("not_a_podcast_feed", 422)
    except (requests.RequestException, RuntimeError) as e:
        _log_warn(f"pod episodes failed ({feed_id or feed_url}): {e}")
        return _bad("upstream_unavailable", 502)
    eps.sort(key=lambda x: x["published"], reverse=True)
    out = {"show": show, "episodes": eps,
           "unplayable": sum(1 for e in eps if not e["playable"])}
    _episode_cache.put(key, out, EPISODES_TTL)
    return jsonify(out)


@bp.route("/health")
def health():
    status = {
        "podcastindex": "not_configured",
        "itunes": "unknown",
        # Without feedparser, feeds still work through the built-in parser.
        "feedparser": "ok" if feedparser is not None else "missing (using built-in parser)",
    }
    if pi_configured():
        try:
            d = _pi_get("/search/byterm", {"q": "news", "max": 1})
            status["podcastindex"] = "ok" if str(d.get("status")).lower() == "true" else "error"
        except requests.HTTPError as e:
            status["podcastindex"] = "auth_failed" if e.response is not None and e.response.status_code in (401, 403) else "error"
        except requests.RequestException:
            status["podcastindex"] = "unreachable"
    try:
        r = _session.get(ITUNES_SEARCH, params={"media": "podcast", "term": "news", "limit": 1}, timeout=6)
        status["itunes"] = "ok" if r.ok else "error"
    except requests.RequestException:
        status["itunes"] = "unreachable"
    status["ok"] = "ok" in (status["podcastindex"], status["itunes"])
    return jsonify(status)


def register_pod(app, config, log=None):
    """Attach the podcast blueprint. Call BEFORE register_v1 so the routes
    also get /api/v1/pod/* aliases."""
    global _cfg, _log
    _cfg = config
    _log = log
    app.register_blueprint(bp)
