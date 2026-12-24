"""
Song recognition — "what's this song?".

The app records ~10 seconds from the microphone and posts it here. We work out
the song in up to two ways and then find it on JioSaavn so it can be played:

1. ACRCloud audio fingerprinting, if keys are in config.json
   ("acrcloud": {"host": "...", "access_key": "...", "access_secret": "..."}).
   This is how Shazam-style apps work and is the most accurate.
2. Gemini listening to the clip (uses the existing Gemini key): it names the song
   when it recognises it, and otherwise writes down the words it hears, which we
   then search for. Good for well-known songs; weaker for obscure ones.
"""
import base64
import hashlib
import hmac
import json
import re
import time
from difflib import SequenceMatcher

import requests

PROMPT = """You are listening to a short recording of music playing nearby (often an Indian film song — Telugu, Hindi, Tamil, Kannada, Malayalam — but it can be anything).
Identify the song if you genuinely recognise it. Do not guess a famous song just because the style is similar.
Reply with JSON only:
{"title": "", "artist": "", "film_or_album": "", "language": "", "confidence": "high|medium|low|none",
 "lyrics_heard": "the words you can hear, in their original script", "lyrics_roman": "the same words in English letters"}
Use empty strings for anything you don't know. If there is no music or no singing, set confidence to "none"."""


def _acrcloud(cfg, audio, log):
    host, key, secret = cfg.get("host"), cfg.get("access_key"), cfg.get("access_secret")
    if not (host and key and secret):
        return None
    ts = str(int(time.time()))
    to_sign = "\n".join(["POST", "/v1/identify", key, "audio", "1", ts])
    sig = base64.b64encode(hmac.new(secret.encode(), to_sign.encode(), hashlib.sha1).digest()).decode()
    try:
        r = requests.post(f"https://{host}/v1/identify",
                          files={"sample": ("clip.m4a", audio)},
                          data={"access_key": key, "sample_bytes": str(len(audio)), "timestamp": ts,
                                "signature": sig, "data_type": "audio", "signature_version": "1"},
                          timeout=20)
        d = r.json()
    except Exception as e:
        log.warning(f"ACRCloud failed: {e}")
        return None
    music = (d.get("metadata") or {}).get("music") or []
    if not music:
        return {"confidence": "none"}
    m = music[0]
    return {"title": m.get("title", ""), "artist": ", ".join(a.get("name", "") for a in m.get("artists", [])),
            "film_or_album": (m.get("album") or {}).get("name", ""), "language": m.get("language", ""),
            "confidence": "high", "engine": "acrcloud"}


def _gemini(key, audio, mime, log):
    if not key:
        return None
    body = {
        "contents": [{"parts": [
            {"inline_data": {"mime_type": mime, "data": base64.b64encode(audio).decode()}},
            {"text": PROMPT}]}],
        "generationConfig": {"temperature": 0.1, "maxOutputTokens": 600,
                             "responseMimeType": "application/json", "thinkingConfig": {"thinkingBudget": 0}},
    }
    for model in ("gemini-2.5-flash", "gemini-2.0-flash"):
        try:
            r = requests.post(f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
                              params={"key": key}, json=body, timeout=40)
            if r.status_code != 200:
                log.warning(f"Gemini identify {model}: HTTP {r.status_code} {r.text[:160]}")
                continue
            parts = (r.json().get("candidates") or [{}])[0].get("content", {}).get("parts", [])
            text = "".join(p.get("text", "") for p in parts).strip()
            text = re.sub(r"^```(json)?|```$", "", text).strip()
            d = json.loads(text)
            d["engine"] = "gemini"
            return d
        except Exception as e:
            log.warning(f"Gemini identify {model} failed: {e}")
    return None


def _similar(a, b):
    a, b = re.sub(r"[^a-z0-9 ]", "", (a or "").lower()), re.sub(r"[^a-z0-9 ]", "", (b or "").lower())
    return SequenceMatcher(None, a, b).ratio() if a and b else 0.0


def find_matches(saavn, norm, guess):
    """Search JioSaavn for the guess; best matches first."""
    title, artist, album = guess.get("title", ""), guess.get("artist", ""), guess.get("film_or_album", "")
    queries = []
    if title:
        queries += [f"{title} {album}".strip(), f"{title} {artist.split(',')[0]}".strip(), title]
    words = (guess.get("lyrics_roman") or "").strip()
    if words:
        queries.append(" ".join(words.split()[:8]))
    seen, scored = set(), []
    for q in dict.fromkeys(q for q in queries if q):
        try:
            d = saavn({"__call": "search.getResults", "n": "10", "p": "1", "q": q})
        except Exception:
            continue
        for s in d.get("results", []):
            if s.get("type") != "song":
                continue
            n = norm(s)
            if n["id"] in seen:
                continue
            seen.add(n["id"])
            score = _similar(n.get("title"), title) * 2 + _similar(n.get("album"), album) + \
                _similar(n.get("artist"), artist) * .5 if title else 0.5
            scored.append((score, n))
    scored.sort(key=lambda x: -x[0])
    return [n for _, n in scored[:6]]


def identify(audio, mime, config, saavn, norm, log):
    if not audio or len(audio) < 4000:
        return {"error": "too_short"}
    if len(audio) > 3_000_000:
        return {"error": "too_long"}
    guess = None
    if config.get("acrcloud"):
        guess = _acrcloud(config["acrcloud"], audio, log)
    if not guess or guess.get("confidence") == "none":
        g2 = _gemini(config.get("gemini_api_key", ""), audio, mime, log)
        if g2:
            guess = g2
    if not guess:
        return {"error": "unavailable"}
    if guess.get("confidence") == "none" and not guess.get("lyrics_roman"):
        return {"guess": guess, "matches": []}
    return {"guess": guess, "matches": find_matches(saavn, norm, guess)}
