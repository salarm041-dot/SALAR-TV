#!/usr/bin/env python3
"""Refresh the official IRIB national and provincial radio directory.

Only entries whose live-player page exposes a direct HLS manifest and whose
manifest responds with #EXTM3U are included. Existing independent stations are
preserved; official entries replace same-name legacy entries.
"""
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import URLError, HTTPError
from urllib.parse import unquote
import html, json, re, time

PLAYLIST = Path("patch/radio-candidates.m3u")
REPORT = Path("iran-radio-directory-report.json")
BASE = "https://radio.iranseda.ir"
HEADERS = {
    "User-Agent": "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36",
    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    "Accept-Language": "fa-IR,fa;q=0.9,en;q=0.8",
    "Referer": BASE + "/",
}

def get(url, timeout=18):
    req = Request(url, headers=HEADERS)
    with urlopen(req, timeout=timeout) as response:
        return response.status, response.read(2_000_000).decode("utf-8", "replace"), response.headers.get("Content-Type", "")

def clean(value):
    return html.unescape(re.sub(r"<[^>]+>", " ", value or "")).replace("\u200c", " ").strip()

def fetch_channels(kind):
    url = f"{BASE}/radiolist/?VALID=TRUE&t={kind}"
    _, page, _ = get(url)
    found = {}
    for article in page.split('<article class="col-plus-lg-4')[1:]:
        match = re.search(r"live/\?VALID=TRUE&(?:amp;)?ch=(\d+)", article)
        name_match = re.search(r"<h4[^>]*>(.*?)</h4>", article, re.S)
        if not match or not name_match:
            continue
        channel_id = match.group(1)
        name = clean(name_match.group(1))
        if name:
            found[channel_id] = name
    return found

def live_url(channel_id):
    _, page, _ = get(f"https://player.iranseda.ir/live-player/?VALID=TRUE&CH={channel_id}")
    match = re.search(r'property="og:video:url"\s+content="([^"]+)"', page, re.I)
    if not match:
        match = re.search(r'content="([^"]+)"\s+property="og:video:url"', page, re.I)
    if not match:
        return None
    stream = html.unescape(match.group(1)).replace("&amp;", "&")
    if not stream.startswith(("http://", "https://")):
        return None
    status, body, ctype = get(stream, timeout=14)
    if status not in (200, 206) or "#EXTM3U" not in body[:8192]:
        return None
    return stream

def parse_existing(text):
    rows = []
    meta = None
    for raw in text.splitlines():
        line = raw.strip()
        if line.startswith("#EXTINF"):
            meta = line
        elif line.startswith(("http://", "https://")) and meta:
            rows.append((meta, line))
            meta = None
    return rows

def norm(name):
    name = name.lower().replace("ي", "ی").replace("ك", "ک").replace("\u200c", "")
    return re.sub(r"[^\w]", "", name, flags=re.UNICODE)

def main():
    old = PLAYLIST.read_text(encoding="utf-8-sig") if PLAYLIST.exists() else "#EXTM3U\n"
    rows = parse_existing(old)
    added, failed, totals = [], [], {}
    for kind, group in (("radio", "ایران / شبکه‌های سراسری رادیو"),
                        ("ostani", "ایران / شبکه‌های استانی رادیو")):
        try:
            channels = fetch_channels(kind)
            totals[kind] = len(channels)
        except Exception as exc:
            failed.append({"kind": kind, "stage": "directory", "error": type(exc).__name__ + ": " + str(exc)[:180]})
            continue
        for channel_id, name in channels.items():
            try:
                stream = live_url(channel_id)
                if not stream:
                    failed.append({"kind": kind, "id": channel_id, "name": name, "stage": "stream", "error": "No verified HLS manifest"})
                    continue
                meta = f'#EXTINF:-1 group-title="{group}",{name}'
                key = norm(name)
                rows = [(m, u) for (m, u) in rows if not (norm(m.split(",", 1)[-1]) == key and ("شبکه‌های استانی" in m or "شبکه‌های سراسری" in m))]
                rows.append((meta, stream))
                added.append({"kind": kind, "id": channel_id, "name": name, "url": stream})
            except Exception as exc:
                failed.append({"kind": kind, "id": channel_id, "name": name, "stage": "stream", "error": type(exc).__name__ + ": " + str(exc)[:180]})
    seen = set()
    output = ["#EXTM3U"]
    for meta, stream in rows:
        key = stream.strip().lower()
        if key and key not in seen:
            seen.add(key)
            output.extend((meta, stream))
    PLAYLIST.write_text("\n".join(output) + "\n", encoding="utf-8")
    report = {
        "checked_at_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "directory_counts": totals,
        "verified_official_streams_added_or_updated": len(added),
        "verified_streams": added,
        "failed_or_unverified": failed,
    }
    REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({"directory_counts": totals, "verified": len(added), "failed": len(failed)}, ensure_ascii=False))
    if totals.get("ostani", 0) < 30:
        print("WARNING: official provincial directory returned fewer than 30 entries; existing playlist retained where unverified.")

if __name__ == "__main__":
    main()
