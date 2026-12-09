#!/usr/bin/env python3
"""Fetch and segment-validate official IranSeda live radio streams at build time."""
from concurrent.futures import ThreadPoolExecutor
from html import unescape
from pathlib import Path
from urllib.parse import urljoin
from urllib.request import Request, urlopen
import re, sys, time

BASE = "https://radio.iranseda.ir"
PLAYER = "https://player.iranseda.ir"
PLAYLIST = Path("patch/radio-candidates.m3u")
HEADERS = {
    "User-Agent": "Mozilla/5.0 (Linux; Android 11) SALAR-TV/1.0",
    "Accept": "application/vnd.apple.mpegurl,application/x-mpegURL,*/*",
}

def get(url, timeout=14, limit=512*1024):
    req = Request(url, headers=HEADERS)
    with urlopen(req, timeout=timeout) as r:
        return r.status, r.read(limit).decode("utf-8", "replace")

def clean(s):
    return re.sub(r"\s+", " ", unescape(re.sub(r"<[^>]+>", " ", s or ""))).strip()

def parse_channels(kind):
    url = f"{BASE}/radiolist/?VALID=TRUE&t={kind}"
    _, page = get(url)

    # Channel IDs and card titles are not in the same page-wide order.
    # Pair each ID with the text of its own navigation anchor instead.
    provincial_names = {
        "البرز", "خوزستان", "کردستان", "یزد", "مازندران",
        "چهارمحالوبختیاری", "گلستان", "آذربایجانغربی",
        "آذربایجانشرقی", "اردبیل", "کرمانشاه", "ایلام", "کرمان",
        "خلیجفارس", "گیلان", "قم", "مرکزی", "همدان", "زنجان",
        "سمنان", "کیش", "کهکیلویهوبویراحمد", "بوشهر", "فارس",
        "اصفهان", "لرستان", "آبادان", "خراسانرضوی",
        "خراسانجنوبی", "خراسانشمالی", "مهاباد", "سیستانوبلوچستان",
        "قزوین", "کاشان", "مریوان", "مراغه", "زابل"
    }

    out, seen = [], set()
    anchors = re.findall(
        r'<a\\b[^>]*href=["\\']([^"\\']*(?:ch|CH)=\\d+[^"\\']*)["\\'][^>]*>(.*?)</a>',
        page, re.I | re.S
    )
    for href, body in anchors:
        match = re.search(r'(?:[?&]|&amp;)(?:ch|CH)=(\\d+)', href, re.I)
        if not match:
            continue
        ch = match.group(1)
        name = clean(body)
        if not name:
            alt = re.search(r'alt=["\\']([^"\\']+)["\\']', body, re.I)
            name = clean(alt.group(1)) if alt else ""
        name = re.sub(r"^رادیو\\s*", "", name).strip()
        key = norm(name)
        if not name or ch in seen:
            continue
        is_provincial = key in provincial_names
        if (kind == "ostani") != is_provincial:
            continue
        seen.add(ch)
        out.append((ch, "رادیو " + name))

    if not out:
        print(f"IRANSEDA PARSE DEBUG {kind}: id_name_anchors={len(anchors)}, page_bytes={len(page.encode('utf-8'))}")
    return out

def stream_candidates(channel):
    ch, _ = channel
    found = []
    for url in (
        f"{BASE}/live/?VALID=TRUE&ch={ch}",
        f"{PLAYER}/live-player/?VALID=TRUE&CH={ch}",
    ):
        try:
            _, page = get(url)
            m = re.search(r'property="og:video:url"\s+content="([^"]+)"', page, re.I)
            if m:
                candidate = unescape(m.group(1)).strip()
                if candidate not in found:
                    found.append(candidate)
        except Exception:
            pass
    return found

def playlist_has_media(url):
    try:
        status, body = get(url, timeout=14, limit=256*1024)
        if status not in (200, 206) or "#EXTM3U" not in body[:4096]:
            return False
        rows = [x.strip() for x in body.splitlines() if x.strip()]
        targets = []
        for i, row in enumerate(rows):
            if row.startswith("#EXT-X-STREAM-INF:"):
                nxt = next((x for x in rows[i+1:] if not x.startswith("#")), None)
                if nxt:
                    targets.append(urljoin(url, nxt))
        if not targets:
            targets = [url]
        for target in targets[:2]:
            try:
                _, child = get(target, timeout=12, limit=256*1024)
                if "#EXTM3U" not in child[:4096]:
                    continue
                lines = [x.strip() for x in child.splitlines() if x.strip()]
                seg = None
                for i, row in enumerate(lines):
                    if row.startswith("#EXTINF:"):
                        seg = next((x for x in lines[i+1:] if not x.startswith("#")), None)
                        if seg:
                            break
                if not seg:
                    continue
                req = Request(urljoin(target, seg), headers={**HEADERS, "Range": "bytes=0-2047"})
                with urlopen(req, timeout=12) as r:
                    if r.status in (200, 206) and r.read(2048):
                        return True
            except Exception:
                continue
        return False
    except Exception:
        return False

def norm(s):
    return re.sub(r"[\s‌]+", "", s).replace("ي", "ی").replace("ك", "ک").strip("()（）")

def main():
    if not PLAYLIST.exists():
        raise SystemExit("radio-candidates.m3u is missing")
    original = PLAYLIST.read_text(encoding="utf-8-sig")
    entries = []
    pending = None
    for line in original.splitlines():
        if line.startswith("#EXTINF"):
            pending = line
        elif line.startswith(("http://", "https://")) and pending:
            entries.append([pending, line])
            pending = None

    fetched = []
    for kind in ("radio", "ostani"):
        try:
            fetched.extend((kind, ch, name) for ch, name in parse_channels(kind))
        except Exception as e:
            print(f"IRANSEDA LIST WARNING {kind}: {type(e).__name__}: {e}")

    # Keep one entry per channel ID/name, then fetch and test streams concurrently.
    unique = {}
    for kind, ch, name in fetched:
        unique[(kind, ch)] = (kind, ch, name)
    def inspect(item):
        kind, ch, name = item
        for url in stream_candidates((ch, name)):
            if playlist_has_media(url):
                return kind, ch, name, url
        return kind, ch, name, None

    with ThreadPoolExecutor(max_workers=8) as pool:
        results = list(pool.map(inspect, unique.values()))

    added = replaced = failed = 0
    for kind, ch, name, url in results:
        if not url:
            failed += 1
            print(f"UNVERIFIED {kind} {name} (channel {ch})")
            continue
        group = "ایران / شبکه‌های استانی رادیو" if kind == "ostani" else "ایران / شبکه‌های سراسری رادیو"
        target = norm(name)
        match = None
        for entry in entries:
            meta = entry[0]
            gm = re.search(r'group-title="([^"]*)"', meta)
            if not gm or "شبکه‌های" not in gm.group(1):
                continue
            existing = norm(meta.split(",", 1)[-1])
            if target == existing or (target and (target in existing or existing in target)):
                match = entry
                break
        if match:
            match[1] = url
            match[0] = re.sub(r'group-title="[^"]*"', f'group-title="{group}"', match[0])
            replaced += 1
        else:
            entries.append([f'#EXTINF:-1 group-title="{group}",{name}', url])
            added += 1
        print(f"VERIFIED {kind} {name} | {url}")

    lines = ["#EXTM3U", "# IranSeda live streams; only entries with a fetched HLS media segment are added/updated."]
    for meta, url in entries:
        lines.extend((meta, url))
    PLAYLIST.write_text("\n".join(lines) + "\n", encoding="utf-8")
    report = Path("iranseda-radio-build-report.txt")
    report.write_text(
        f"checked_at_utc={time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}\n"
        f"listed_channels={len(unique)}\nverified_or_updated={len(results)-failed}\n"
        f"added={added}\nreplaced={replaced}\nunverified={failed}\n",
        encoding="utf-8",
    )
    print(f"IRANSEDA RADIO: {len(results)-failed}/{len(results)} verified; {added} added, {replaced} updated, {failed} unavailable/unverified.")
    # Do not fail the whole APK build because the broadcaster/CDN is temporarily unavailable.

if __name__ == "__main__":
    main()
