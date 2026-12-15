"""
Naada Hits — one Top 50 per language, combined from several free charts,
plus "Fresh singles": new and pre-release film songs as soon as JioSaavn
has them.

Sources (all free, no keys):
  • JioSaavn language charts  — already playable, language known
  • YouTube Charts, weekly top songs (India / global) — the public page's
    own data call (charts.youtube.com/youtubei/v1/browse); unofficial
  • Apple Music most-played (India / US) — Apple's official RSS JSON feed

Ranks from YouTube and Apple are only titles + artists, so each entry is
matched to a JioSaavn song (title + artist similarity, film name as a
tie-breaker). A match must be confident; otherwise the entry is listed as
"not on JioSaavn yet" — we never play a different song by mistake.

Billboard India is deliberately not used: its site sends automated
requests to a paid gateway.

Everything is cached in hits.db (SQLite, WAL) so several gunicorn workers
share it; charts rebuild in the background at most every few hours.
"""
import difflib
import json
import os
import re
import sqlite3
import threading
import time
import unicodedata
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone

import requests
from flask import Blueprint, jsonify, request

bp = Blueprint("hits", __name__, url_prefix="/api/hits")

UA = ("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36")
CHART_TTL = 4 * 3600          # rebuild a language's chart after 4 h
SOURCE_TTL = 3 * 3600         # refetch an outside chart after 3 h
MATCH_TTL = 14 * 86400        # a confident match is good for two weeks
MISS_TTL = 12 * 3600          # retry a miss twice a day (it may land on JioSaavn)
FRESH_TTL = 3 * 3600
TOP_N = 50
IST = timezone(timedelta(hours=5, minutes=30))

# Which outside charts feed which language. Indian languages use India's
# charts; English leans on the global YouTube chart and Apple US.
LANG_SOURCES = {
    "telugu":  [("youtube", "in"), ("apple", "in"), ("saavn", "telugu")],
    "hindi":   [("youtube", "in"), ("apple", "in"), ("saavn", "hindi")],
    "tamil":   [("youtube", "in"), ("apple", "in"), ("saavn", "tamil")],
    "punjabi": [("youtube", "in"), ("apple", "in")],
    "english": [("youtube", "global"), ("apple", "us"), ("apple", "in"), ("saavn", "english")],
}
SOURCE_WEIGHT = {"youtube": 1.0, "apple": 0.8, "saavn": 1.0}
SOURCE_LABEL = {"youtube": "YouTube", "apple": "Apple Music", "saavn": "JioSaavn"}

# Hints for entries we couldn't match (so they still land in the right language).
_LANG_HINTS = {
    "telugu": ("[telugu]", "telugu"), "tamil": ("[tamil]", "tamil"),
    "hindi": ("[hindi]", "bollywood", "hindi"), "punjabi": ("[punjabi]", "punjabi"),
}

_saavn = None          # app.saavn
_norm = None           # app.norm
_chart_songs = None    # app._chart_songs(lang) -> [song]
_log = None
_db_path = None
_building = set()
_build_lock = threading.Lock()
_http = requests.Session()
_http.headers.update({"User-Agent": UA, "Accept-Language": "en-IN,en;q=0.9"})


def _info(msg):
    if _log:
        _log.info(msg)


def _warn(msg):
    if _log:
        _log.warning(msg)


# ── Storage ────────────────────────────────────────────────────────────────
def _db():
    conn = sqlite3.connect(_db_path, timeout=15)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL")
    conn.executescript("""
    CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT NOT NULL, at REAL NOT NULL);
    CREATE TABLE IF NOT EXISTS matches (k TEXT PRIMARY KEY, song TEXT, at REAL NOT NULL);
    CREATE TABLE IF NOT EXISTS snaps (lang TEXT, day TEXT, ids TEXT NOT NULL, PRIMARY KEY (lang, day));
    """)
    return conn


def _kv_get(conn, k, ttl):
    row = conn.execute("SELECT v, at FROM kv WHERE k=?", (k,)).fetchone()
    if row and time.time() - row["at"] < ttl:
        return json.loads(row["v"])
    return None


def _kv_any(conn, k):
    row = conn.execute("SELECT v, at FROM kv WHERE k=?", (k,)).fetchone()
    return (json.loads(row["v"]), row["at"]) if row else (None, 0)


def _kv_put(conn, k, v):
    with conn:
        conn.execute("INSERT OR REPLACE INTO kv(k, v, at) VALUES(?,?,?)", (k, json.dumps(v), time.time()))


# ── Text matching ──────────────────────────────────────────────────────────
_FROM = re.compile(r"""[\(\[\-–|]\s*from\s*(?:the\s*)?(?:movie|film)?\s*[:"“']?\s*([^"”')\]]+)["”']?\s*[\)\]]?""", re.I)
_NOISE = re.compile(
    r"\((?:[^)]*(?:remix|version|lyrical|lyric|video|audio|official|full song|reprise|lofi|slowed)[^)]*)\)"
    r"|\[[^\]]*\]|\|.*$|\s-\s.*$", re.I)
_FEAT = re.compile(r"\b(?:feat\.?|ft\.?|featuring)\b.*$", re.I)


def film_of(title):
    m = _FROM.search(title or "")
    return m.group(1).strip().strip('"“”\'') if m else ""


def clean_title(title):
    t = _FROM.sub("", title or "")
    t = _NOISE.sub("", t)
    t = _FEAT.sub("", t)
    return t.strip(" -–|")


def norm_text(s):
    s = unicodedata.normalize("NFKD", s or "").encode("ascii", "ignore").decode().lower()
    s = re.sub(r"[^a-z0-9 ]+", " ", s)
    # Common transliteration wobble: aa/a, ee/i, oo/u, double consonants.
    s = s.replace("aa", "a").replace("ee", "i").replace("oo", "u")
    s = re.sub(r"(.)\1+", r"\1", s)
    return " ".join(s.split())


def _artists(s):
    parts = re.split(r",|&| and | x | X |\bfeat\.?|\bft\.?|featuring", s or "")
    return {norm_text(p) for p in parts if norm_text(p)}


def match_score(entry, cand):
    """0..1 — how sure we are that JioSaavn song `cand` is chart `entry`."""
    t1, t2 = norm_text(clean_title(entry["title"])), norm_text(clean_title(cand.get("title", "")))
    if not t1 or not t2:
        return 0.0
    title_sim = difflib.SequenceMatcher(None, t1, t2).ratio()
    if t1 in t2 or t2 in t1:
        title_sim = max(title_sim, 0.9)
    a1 = _artists(entry.get("artist", ""))
    a2 = _artists(cand.get("artist", "")) | _artists(cand.get("singers", ""))
    artist_hit = any(
        x == y or (len(x) > 3 and (x in y or y in x)) or difflib.SequenceMatcher(None, x, y).ratio() > 0.85
        for x in a1 for y in a2)
    film = norm_text(film_of(entry["title"]))
    film_hit = bool(film) and film in norm_text(cand.get("album", ""))
    score = 0.65 * title_sim + (0.25 if artist_hit else 0) + (0.15 if film_hit else 0)
    return min(score, 1.0)


MATCH_MIN = 0.8


def _search_saavn(q):
    d = _saavn({"__call": "search.getResults", "n": "10", "p": "1", "q": q})
    return [_norm(s) for s in d.get("results", []) if isinstance(s, dict) and s.get("type") == "song"]


def match_entry(conn, entry):
    """Find the JioSaavn song for a chart entry. Cached, including misses."""
    key = norm_text(clean_title(entry["title"])) + "|" + norm_text(entry.get("artist", ""))[:60]
    row = conn.execute("SELECT song, at FROM matches WHERE k=?", (key,)).fetchone()
    if row:
        age = time.time() - row["at"]
        if row["song"] and age < MATCH_TTL:
            return json.loads(row["song"])
        if not row["song"] and age < MISS_TTL:
            return None
    title = clean_title(entry["title"])
    first_artist = re.split(r",|&| x |feat", entry.get("artist", ""))[0].strip()
    film = film_of(entry["title"])
    best, best_score = None, 0.0
    for q in (f"{title} {first_artist}", f"{title} {film}" if film else None, title):
        if not q:
            continue
        for cand in _search_saavn(q):
            sc = match_score(entry, cand)
            if sc > best_score:
                best, best_score = cand, sc
        if best_score >= 0.92:
            break
    found = best if best_score >= MATCH_MIN else None
    if found:
        found = {k: v for k, v in found.items() if k != "url"}   # stream URLs expire; resolved at play time
    with conn:
        conn.execute("INSERT OR REPLACE INTO matches(k, song, at) VALUES(?,?,?)",
                     (key, json.dumps(found) if found else None, time.time()))
    return found


# ── Outside charts ─────────────────────────────────────────────────────────
def fetch_youtube(region):
    """YouTube Charts weekly top songs. region: 'in', 'us', … or 'global'."""
    code = "global" if region == "global" else region.lower()
    body = {
        "context": {"client": {"clientName": "WEB_MUSIC_ANALYTICS", "clientVersion": "2.0",
                               "hl": "en", "gl": "IN" if code == "global" else code.upper()}},
        "browseId": "FEmusic_analytics_charts_home",
        "query": f"perspective=CHART_DETAILS&chart_params_country_code={code}"
                 "&chart_params_chart_type=TRACKS&chart_params_period_type=WEEKLY",
    }
    r = _http.post("https://charts.youtube.com/youtubei/v1/browse?alt=json", json=body, timeout=20,
                   headers={"Origin": "https://charts.youtube.com", "Referer": "https://charts.youtube.com/"})
    r.raise_for_status()
    views = _find_key(r.json(), "trackViews") or []
    out = []
    for i, v in enumerate(views):
        meta = v.get("chartEntryMetadata") or {}
        title = v.get("name") or ""
        if not title:
            continue
        out.append({
            "rank": int(meta.get("currentPosition") or i + 1),
            "title": title,
            "artist": ", ".join(a.get("name", "") for a in (v.get("artists") or []) if a.get("name")),
            "prev": int(meta.get("previousPosition") or 0) or None,
            "weeks": int(meta.get("periodsOnChart") or 0) or None,
            "views": int(v.get("viewCount") or 0) or None,
        })
    return out


def _find_key(obj, key):
    if isinstance(obj, dict):
        if key in obj:
            return obj[key]
        for v in obj.values():
            r = _find_key(v, key)
            if r is not None:
                return r
    elif isinstance(obj, list):
        for v in obj:
            r = _find_key(v, key)
            if r is not None:
                return r
    return None


def fetch_apple(country):
    last = None
    for host in ("rss.marketingtools.apple.com", "rss.applemarketingtools.com"):
        try:
            r = _http.get(f"https://{host}/api/v2/{country}/music/most-played/100/songs.json", timeout=15)
            r.raise_for_status()
            res = (r.json().get("feed") or {}).get("results") or []
            return [{"rank": i + 1, "title": x.get("name", ""), "artist": x.get("artistName", ""),
                     "genres": [g.get("name", "") for g in (x.get("genres") or []) if isinstance(g, dict)],
                     "released": x.get("releaseDate", "")}
                    for i, x in enumerate(res) if x.get("name")]
        except Exception as e:           # try the other hostname
            last = e
    raise last or RuntimeError("apple feed unavailable")


def get_source(conn, kind, region):
    """A chart's entries, cached. Returns (entries, error)."""
    key = f"src:{kind}:{region}"
    cached = _kv_get(conn, key, SOURCE_TTL)
    if cached is not None:
        return cached, None
    try:
        if kind == "youtube":
            entries = fetch_youtube(region)
        elif kind == "apple":
            entries = fetch_apple(region)
        elif kind == "saavn":
            entries = [{"rank": i + 1, "title": s.get("title", ""), "artist": s.get("artist", ""), "song": s}
                       for i, s in enumerate(_chart_songs(region) or [])]
        else:
            entries = []
        if not entries:
            raise RuntimeError("empty chart")
        _kv_put(conn, key, entries)
        return entries, None
    except Exception as e:
        _warn(f"hits: {kind}:{region} failed: {e}")
        stale, _ = _kv_any(conn, key)          # better a day-old chart than none
        return (stale or []), str(e)


# ── Combining ──────────────────────────────────────────────────────────────
def _guess_lang(entry):
    hay = (entry.get("title", "") + " " + " ".join(entry.get("genres") or [])).lower()
    for lang, hints in _LANG_HINTS.items():
        if any(h in hay for h in hints):
            return lang
    return ""


def build_chart(lang):
    conn = _db()
    try:
        sources, errors = [], {}
        for kind, region in LANG_SOURCES.get(lang, []):
            entries, err = get_source(conn, kind, region)
            if err:
                errors[f"{kind}:{region}"] = err
            sources.append((kind, region, entries))

        # Match outside entries to JioSaavn songs (in parallel, cached).
        todo = [e for kind, _, ents in sources if kind != "saavn" for e in ents]
        def work(e):
            c = _db()
            try:
                return match_entry(c, e)
            finally:
                c.close()
        with ThreadPoolExecutor(max_workers=6) as ex:
            found = list(ex.map(work, todo))
        matched = {id(e): s for e, s in zip(todo, found)}

        # Score: each source gives a song (N+1-rank)/N × weight.
        board, misses = {}, []
        for kind, region, ents in sources:
            n = max([len(ents)] + [e["rank"] for e in ents])
            for e in ents:
                song = e.get("song") if kind == "saavn" else matched.get(id(e))
                if not song:
                    if kind != "saavn" and _guess_lang(e) == lang:
                        misses.append({"title": e["title"], "artist": e.get("artist", ""),
                                       "source": SOURCE_LABEL[kind], "rank": e["rank"]})
                    continue
                if is_junk(song, lang):
                    continue
                item = board.setdefault(song["id"], {"song": {k: v for k, v in song.items() if k != "url"},
                                                     "score": 0.0, "ranks": {}})
                label = SOURCE_LABEL[kind] + ("" if region in ("in", lang) else f" {region.upper()}")
                if label in item["ranks"]:
                    continue
                item["ranks"][label] = e["rank"]
                item["score"] += (n + 1 - e["rank"]) / n * SOURCE_WEIGHT[kind]
                if kind == "youtube":
                    item["youtube"] = {"prev": e.get("prev"), "weeks": e.get("weeks"), "views": e.get("views")}
        # Being on several charts at once counts for a little extra.
        items = sorted(board.values(), key=lambda x: -(x["score"] + 0.35 * (len(x["ranks"]) - 1)))[:TOP_N]

        # Movement vs our own snapshot from about a week ago.
        today = datetime.now(IST).date()
        with conn:
            conn.execute("INSERT OR REPLACE INTO snaps(lang, day, ids) VALUES(?,?,?)",
                         (lang, today.isoformat(), json.dumps([x["song"]["id"] for x in items])))
            conn.execute("DELETE FROM snaps WHERE day < ?", ((today - timedelta(days=120)).isoformat(),))
        rows = conn.execute("SELECT day, ids FROM snaps WHERE lang=? ORDER BY day", (lang,)).fetchall()
        week_ago = (today - timedelta(days=7)).isoformat()
        ref = next((json.loads(r["ids"]) for r in reversed(rows) if r["day"] <= week_ago), None)
        days_on = {}
        for r in rows:
            for sid in json.loads(r["ids"]):
                days_on[sid] = days_on.get(sid, 0) + 1
        for pos, x in enumerate(items, 1):
            sid = x["song"]["id"]
            x["rank"] = pos
            x["score"] = round(x["score"], 3)
            if ref is not None:
                x["last"] = (ref.index(sid) + 1) if sid in ref else None
                x["movement"] = "new" if sid not in ref else (x["last"] - pos)
            x["days_on_chart"] = days_on.get(sid, 1)
        rising = [x for x in items if x.get("movement") == "new"
                  or (isinstance(x.get("movement"), int) and x["movement"] >= 5)
                  or (x.get("youtube", {}).get("prev") and x["youtube"]["prev"] - x["ranks"].get("YouTube", 999) >= 10)]
        seen = set(board_titles(items))
        uniq_misses = []
        for m in sorted(misses, key=lambda m: m["rank"]):
            k = norm_text(clean_title(m["title"]))
            if k not in seen:
                seen.add(k)
                uniq_misses.append(m)
        out = {
            "lang": lang, "title": f"Naada Top {len(items)} · {lang.title()}",
            "updated_at": time.time(),
            "sources": [{"id": f"{k}:{r}", "name": SOURCE_LABEL[k] + ("" if r in ("in", lang) else f" {r.upper()}"),
                         "entries": len(e), "ok": f"{k}:{r}" not in errors} for k, r, e in sources],
            "errors": errors, "items": items, "rising": rising[:15], "not_on_saavn": uniq_misses[:15],
            "match_rate": round(sum(1 for s in found if s) / len(found), 2) if found else None,
        }
        _kv_put(conn, f"chart:{lang}", out)
        _info(f"hits: built {lang}: {len(items)} songs, match rate {out['match_rate']}, errors={list(errors)}")
        return out
    finally:
        conn.close()


def board_titles(items):
    return [norm_text(clean_title(x["song"].get("title", ""))) for x in items]


def _rebuild_async(lang):
    with _build_lock:
        if lang in _building:
            return
        _building.add(lang)

    def run():
        try:
            build_chart(lang)
        except Exception as e:
            _warn(f"hits: build {lang} crashed: {e}")
        finally:
            with _build_lock:
                _building.discard(lang)
    threading.Thread(target=run, daemon=True).start()


@bp.route("/chart")
def chart():
    lang = (request.args.get("lang") or "telugu").lower()
    if lang not in LANG_SOURCES:
        return jsonify({"error": "unknown_language", "languages": list(LANG_SOURCES)}), 400
    conn = _db()
    try:
        data, at = _kv_any(conn, f"chart:{lang}")
    finally:
        conn.close()
    fresh = data is not None and time.time() - at < CHART_TTL
    if request.args.get("refresh") == "1" or not fresh:
        _rebuild_async(lang)
    if data is None:
        return jsonify({"lang": lang, "building": True, "items": [], "rising": [], "not_on_saavn": [],
                        "sources": [], "message": "Putting the chart together — this takes about a minute the first time."})
    data = dict(data)
    data["building"] = lang in _building
    return jsonify(data)


# ── Fresh singles (new + pre-release film songs) ───────────────────────────
def _released(raw):
    mi = raw.get("more_info") or {}
    d = mi.get("release_date") or raw.get("release_date") or ""
    try:
        return datetime.strptime(d[:10], "%Y-%m-%d").date()
    except ValueError:
        return None


# JioSaavn's catalogue has placeholder and test uploads ("This is a sample
# trailer - testing"), trailers and teasers. None of them are songs.
_JUNK = re.compile(r"\b(sample|testing|test track|dummy|placeholder|trailer|teaser|promo)\b", re.I)


def is_junk(song, lang=""):
    """True for anything that shouldn't be offered as a new song."""
    title = song.get("title") or ""
    if not title or _JUNK.search(title) or _JUNK.search(song.get("album") or ""):
        return True
    if not (song.get("artist") or "").strip():
        return True
    if song.get("explicit"):
        return True
    dur = int(song.get("duration") or 0)
    if dur and dur < 60:                      # clips, not songs
        return True
    if lang and (song.get("language") or "").lower() != lang:
        return True
    return False


def _iso(d):
    return d.isoformat() if d else ""


def build_fresh(lang):
    conn = _db()
    try:
        d = _saavn({"__call": "content.getAlbums", "n": "50", "p": "1", "language": lang})
        raw = d.get("data") or d.get("_list") or d.get("albums") or []
        if isinstance(raw, dict):
            raw = raw.get("data") or raw.get("albums") or []
        def album_id(a):
            # Singles in this list are type "song" with a SONG id — use their album id.
            t = (a.get("type") or "album").lower()
            if t == "song":
                return str((a.get("more_info") or {}).get("album_id") or "")
            return str(a.get("albumid") or a.get("id") or "") if t == "album" else ""
        albums = [a for a in raw if isinstance(a, dict) and album_id(a)][:40]

        def details(a):
            aid = album_id(a)
            key = f"album:{aid}"
            c = _db()
            try:
                return _details(c, a, aid, key)
            except Exception as e:      # one bad album mustn't sink the whole list
                _warn(f"hits: album {aid}: {e}")
                return {"id": aid, "title": "", "tracks": []}
            finally:
                c.close()

        def _details(c, a, aid, key):
            cached = _kv_get(c, key, 12 * 3600)
            if cached is not None:
                return cached
            det = _saavn({"__call": "content.getAlbumDetails", "albumid": aid})
            tracks = [s for s in (det.get("list") or []) if isinstance(s, dict)]
            val = {"id": aid, "title": det.get("title") or a.get("title", ""),
                   "tracks": [dict(_norm(s), released=_iso(_released(s))) for s in tracks]}
            _kv_put(c, key, val)
            return val

        with ThreadPoolExecutor(max_workers=6) as ex:
            full = list(ex.map(details, albums))

        today = datetime.now(IST).date()
        singles, new_albums = [], []
        for alb in full:
            tracks = [t for t in alb["tracks"] if not is_junk(t, lang)]
            if not tracks:
                continue
            dates = [t["released"] for t in tracks if t.get("released")]
            newest = max(dates) if dates else ""
            if newest and (today - datetime.strptime(newest, "%Y-%m-%d").date()).days > 45:
                continue
            film = film_of(tracks[0]["title"]) or film_of(alb["title"])
            if len(tracks) <= 3:
                for t in tracks:
                    t = {k: v for k, v in t.items() if k != "url"}
                    t["film"] = film_of(t["title"]) or film
                    # A film song released on its own, before the full album.
                    t["pre_release"] = bool(t["film"])
                    singles.append(t)
            else:
                new_albums.append({"id": alb["id"], "title": alb["title"], "songs": len(tracks),
                                   "image": tracks[0].get("image", ""), "artist": tracks[0].get("artist", ""),
                                   "artist_ids": sorted({a["id"] for t in tracks for a in (t.get("artists") or [])}),
                                   "released": newest})
        seen, uniq = set(), []
        for t in singles:                      # the same single uploaded twice
            k = norm_text(clean_title(t["title"])) + "|" + norm_text(t.get("artist", ""))
            if k not in seen:
                seen.add(k)
                uniq.append(t)
        singles = uniq
        singles.sort(key=lambda t: t.get("released") or "", reverse=True)
        new_albums.sort(key=lambda a: a.get("released") or "", reverse=True)
        out = {"lang": lang, "updated_at": time.time(), "singles": singles[:40], "albums": new_albums[:20]}
        _kv_put(conn, f"fresh4:{lang}", out)
        return out
    finally:
        conn.close()


@bp.route("/fresh")
def fresh():
    lang = (request.args.get("lang") or "telugu").lower()
    conn = _db()
    try:
        data = _kv_get(conn, f"fresh4:{lang}", FRESH_TTL)
    finally:
        conn.close()
    if data is None or request.args.get("refresh") == "1":
        data = build_fresh(lang)
    # Songs climbing outside charts that JioSaavn doesn't have yet (e.g. a
    # lyrical video out on YouTube days before the audio release).
    conn = _db()
    try:
        ch, _ = _kv_any(conn, f"chart:{lang}")
    finally:
        conn.close()
    data = dict(data)
    data["coming"] = [m for m in (ch or {}).get("not_on_saavn", []) if film_of(m["title"])][:10]
    return jsonify(data)


_fresh_building = set()


def _rebuild_fresh_async(lang):
    with _build_lock:
        if lang in _fresh_building:
            return
        _fresh_building.add(lang)

    def run():
        try:
            build_fresh(lang)
        except Exception as e:
            _warn(f"hits: fresh {lang} crashed: {e}")
        finally:
            with _build_lock:
                _fresh_building.discard(lang)
    threading.Thread(target=run, daemon=True).start()


def _by_followed(item, ids, names):
    """Is this song/album by someone you follow? Ids first; names as a fallback."""
    item_ids = {a.get("id") for a in (item.get("artists") or [])} | set(item.get("artist_ids") or [])
    if ids & item_ids:
        return True
    have = _artists(item.get("artist", ""))
    return bool(names & have)


@bp.route("/followed")
def followed():
    """New releases (last 45 days) by the artists you follow, across languages.

    Uses the Fresh releases scan, so it costs nothing extra; languages whose
    scan is older than a few hours refresh in the background."""
    ids = {x.strip() for x in (request.args.get("ids") or "").split(",") if x.strip()}
    names = {norm_text(x) for x in (request.args.get("names") or "").split(",") if norm_text(x)}
    langs = [x.strip().lower() for x in (request.args.get("langs") or "telugu,hindi,tamil,english,punjabi").split(",") if x.strip()]
    if not ids and not names:
        return jsonify({"songs": [], "albums": []})
    songs, albums, building = [], [], False
    conn = _db()
    try:
        for lang in langs[:6]:
            data, at = _kv_any(conn, f"fresh4:{lang}")
            if data is None or time.time() - at > FRESH_TTL:
                _rebuild_fresh_async(lang)
                building = building or data is None
            for t in (data or {}).get("singles", []):
                if _by_followed(t, ids, names):
                    songs.append(t)
            for a in (data or {}).get("albums", []):
                if _by_followed(a, ids, names):
                    albums.append(a)
    finally:
        conn.close()
    songs.sort(key=lambda t: t.get("released") or "", reverse=True)
    albums.sort(key=lambda a: a.get("released") or "", reverse=True)
    return jsonify({"songs": songs[:40], "albums": albums[:20], "building": building})


def register_hits(app, saavn, norm, chart_songs, base_dir, log=None):
    """Attach before register_v1 so /api/v1/hits/* aliases exist too."""
    global _saavn, _norm, _chart_songs, _log, _db_path
    _saavn, _norm, _chart_songs, _log = saavn, norm, chart_songs, log
    _db_path = os.path.join(base_dir, "hits.db")
    app.register_blueprint(bp)
