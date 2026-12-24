"""
Song recognition — "what's this song?".

The app records ~10 seconds from the microphone and posts it here. We try
recognition engines in order until one names the song, then find it on JioSaavn
so it can be played:

1. Shazam (via the free `shazamio` library — no key). Audio fingerprinting
   against Shazam's catalogue; the most accurate, including Indian film songs.
   Unofficial, so it can break if Shazam changes things — hence the fallback.
2. Gemini listening to the clip (uses the existing Gemini key): names the song
   if it recognises it, otherwise writes down the words it hears for a lyrics
   search.

Each engine returns a Guess dict (or None if it couldn't run):
  {title, artist, film_or_album, language, confidence: high|medium|low|none,
   lyrics_heard, lyrics_roman, engine}
"""
import asyncio
import base64
import json
import re
from difflib import SequenceMatcher

import requests

MIN_BYTES, MAX_BYTES = 4_000, 3_000_000


# ── Engine 1: Shazam ────────────────────────────────────────────────────────

def _shazam_track_to_guess(track):
    """Turn shazamio's `track` object into a Guess."""
    album, lyrics = "", ""
    for sec in track.get("sections") or []:
        if sec.get("type") == "SONG":
            for m in sec.get("metadata") or []:
                if (m.get("title") or "").lower() == "album":
                    album = m.get("text", "")
        elif sec.get("type") == "LYRICS":
            lyrics = " / ".join((sec.get("text") or [])[:4])
    return {
        "title": track.get("title", ""),
        "artist": track.get("subtitle", ""),
        "film_or_album": album,
        "language": "",
        "confidence": "high",
        "lyrics_heard": lyrics,
        "lyrics_roman": "",
        "engine": "shazam",
    }


def shazam_engine(audio, mime, config, log, timeout=25):
    try:
        from shazamio import Shazam   # pip install shazamio
    except ImportError:
        log.info("Identify: shazamio not installed — skipping Shazam")
        return None

    async def run():
        return await asyncio.wait_for(Shazam().recognize(audio), timeout)

    try:
        out = asyncio.run(run())
    except Exception as e:
        log.warning(f"Identify: Shazam failed: {e.__class__.__name__}: {e}")
        return None
    track = (out or {}).get("track")
    return _shazam_track_to_guess(track) if track else {"confidence": "none", "engine": "shazam"}


# ── Engine 2: Gemini ────────────────────────────────────────────────────────

GEMINI_PROMPT = """You are listening to a short recording of music playing nearby (often an Indian film song — Telugu, Hindi, Tamil, Kannada, Malayalam — but it can be anything).
Identify the song if you genuinely recognise it. Do not guess a famous song just because the style is similar.
Reply with JSON only:
{"title": "", "artist": "", "film_or_album": "", "language": "", "confidence": "high|medium|low|none",
 "lyrics_heard": "the words you can hear, in their original script", "lyrics_roman": "the same words in English letters"}
Use empty strings for anything you don't know. If there is no music or no singing, set confidence to "none"."""

GEMINI_MODELS = ("gemini-2.5-flash", "gemini-2.0-flash")


def gemini_engine(audio, mime, config, log):
    key = config.get("gemini_api_key", "")
    if not key:
        return None
    body = {
        "contents": [{"parts": [
            {"inline_data": {"mime_type": mime, "data": base64.b64encode(audio).decode()}},
            {"text": GEMINI_PROMPT}]}],
        "generationConfig": {"temperature": 0.1, "maxOutputTokens": 600,
                             "responseMimeType": "application/json", "thinkingConfig": {"thinkingBudget": 0}},
    }
    for model in GEMINI_MODELS:
        try:
            r = requests.post(f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
                              params={"key": key}, json=body, timeout=40)
            if r.status_code != 200:
                log.warning(f"Identify: Gemini {model} HTTP {r.status_code} {r.text[:160]}")
                continue
            parts = (r.json().get("candidates") or [{}])[0].get("content", {}).get("parts", [])
            text = re.sub(r"^```(json)?|```$", "", "".join(p.get("text", "") for p in parts).strip()).strip()
            guess = json.loads(text)
            guess["engine"] = "gemini"
            return guess
        except Exception as e:
            log.warning(f"Identify: Gemini {model} failed: {e}")
    return None


ENGINES = [shazam_engine, gemini_engine]


# ── Finding it on JioSaavn ──────────────────────────────────────────────────

def _similar(a, b):
    a, b = (re.sub(r"[^a-z0-9 ]", "", (x or "").lower()) for x in (a, b))
    return SequenceMatcher(None, a, b).ratio() if a and b else 0.0


def find_matches(saavn, norm, guess, limit=6):
    """Search JioSaavn for the guess; closest title/album/artist first."""
    title, artist, album = guess.get("title", ""), guess.get("artist", ""), guess.get("film_or_album", "")
    first_artist = re.split(r",|&| feat\.? | ft\.? ", artist)[0].strip()
    queries = [f"{title} {album}", f"{title} {first_artist}", title] if title else []
    words = (guess.get("lyrics_roman") or "").strip()
    if words:
        queries.append(" ".join(words.split()[:8]))

    seen, scored = set(), []
    for q in dict.fromkeys(q.strip() for q in queries if q.strip()):
        try:
            results = saavn({"__call": "search.getResults", "n": "10", "p": "1", "q": q}).get("results", [])
        except Exception:
            continue
        for s in results:
            if s.get("type") != "song":
                continue
            song = norm(s)
            if song["id"] in seen:
                continue
            seen.add(song["id"])
            score = (_similar(song.get("title"), title) * 2 + _similar(song.get("album"), album)
                     + _similar(song.get("artist"), artist) * .5) if title else 0.5
            scored.append((score, song))
    scored.sort(key=lambda x: -x[0])
    return [s for _, s in scored[:limit]]


# ── The pipeline ────────────────────────────────────────────────────────────

def identify(audio, mime, config, saavn, norm, log, engines=None):
    if not audio or len(audio) < MIN_BYTES:
        return {"error": "too_short"}
    if len(audio) > MAX_BYTES:
        return {"error": "too_long"}

    guess, tried = None, []
    for engine in engines or ENGINES:
        g = engine(audio, mime, config, log)
        if g is None:
            continue
        tried.append(g.get("engine", "?"))
        if guess is None or g.get("confidence") != "none":
            guess = g
        if g.get("confidence") != "none":
            break

    if guess is None:
        return {"error": "unavailable", "tried": tried}
    if guess.get("confidence") == "none" and not guess.get("lyrics_roman"):
        return {"guess": guess, "matches": [], "tried": tried}
    return {"guess": guess, "matches": find_matches(saavn, norm, guess), "tried": tried}
