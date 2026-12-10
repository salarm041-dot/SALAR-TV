#!/usr/bin/env python3
"""Discover, validate and merge Persian-language radio streams before APK packaging."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from urllib.parse import urljoin
import json, re, time

PLAYLIST = Path("patch/radio-candidates.m3u")
REPORT = Path("radio-directory-report.json")
API = "https://de1.api.radio-browser.info/json/stations"
API_HEADERS = {
    "User-Agent": "SALAR-TV/1.4 (Persian radio directory; contact Salar.m041@gmail.com)",
    "Accept": "application/json",
}
STREAM_HEADERS = {
    "User-Agent": "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36",
    "Icy-MetaData": "1",
    "Accept": "application/vnd.apple.mpegurl,application/x-mpegURL,audio/*,*/*",
}

PERSIAN_NAME_MAP = {
    "rfe/rl radio farda": "رادیو فردا",
    "rfi persian": "رادیو فرانسه فارسی",
    "radio yar plus2": "رادیو یار پلاس ۲",
    "radio sarcheshme": "رادیو سرچشمه",
    "radio varzesh": "رادیو ورزش",
    "hamsafar": "رادیو همسفر",
    "iran on air": "ایران آن ایر",
    "radio mokashefeh": "رادیو مکاشفه",
    "radio zza (zan zendegi azadi)": "رادیو ZZA",
    "persian vibe radio": "پرشین وایب",
    "radio hamrah رادیو همراه": "رادیو همراه",
    "radio yar la": "رادیو یار لس‌آنجلس",
    "radio shadi": "رادیو شادی",
    "hope for tomorrow": "امید برای فردا",
    "parastande - bashde persian christian worship": "پرستنده",
    "translation of the quran in farsi": "ترجمهٔ فارسی قرآن",
    "radio faaz": "رادیو فاز",
    "radio mojahed - رادیو مجاهد": "رادیو مجاهد",
    "radio mojdeh": "رادیو مژده",
    "radio navahang": "رادیو نواهنگ",
    "go": "رادیو گو",
}

def norm(value):
    value = (value or "").lower().replace("ي", "ی").replace("ك", "ک")
    return re.sub(r"[^\w\u0600-\u06ff]+", "", value, flags=re.UNICODE)

def fetch_json(path):
    req = Request(API + path, headers=API_HEADERS)
    with urlopen(req, timeout=25) as response:
        return json.loads(response.read().decode("utf-8", "replace"))

def check_hls(url, body):
    rows = [line.strip() for line in body.splitlines() if line.strip()]
    variants = []
    for index, row in enumerate(rows):
        if row.startswith("#EXT-X-STREAM-INF:"):
            nxt = next((x for x in rows[index + 1:] if not x.startswith("#")), None)
            if nxt:
                variants.append(urljoin(url, nxt))
    targets = variants[:2] or [url]
    for target in targets:
        try:
            req = Request(target, headers=STREAM_HEADERS)
            with urlopen(req, timeout=14) as response:
                child = response.read(256 * 1024).decode("utf-8", "replace")
            if "#EXTM3U" not in child[:4096]:
                continue
            lines = [x.strip() for x in child.splitlines() if x.strip()]
            segment = None
            for index, row in enumerate(lines):
                if row.startswith("#EXTINF:"):
                    segment = next((x for x in lines[index + 1:] if not x.startswith("#")), None)
                    if segment:
                        break
            if not segment:
                continue
            req = Request(urljoin(target, segment), headers={**STREAM_HEADERS, "Range": "bytes=0-2047"})
            with urlopen(req, timeout=14) as response:
                if response.status in (200, 206) and response.read(2048):
                    return True
        except Exception:
            continue
    return False

def inspect_station(station):
    url = station.get("url_resolved") or station.get("url") or ""
    if not url.startswith(("http://", "https://")):
        return None
    if "live02.rfi.fr" in url.lower():
        return None  # The RFI Persian endpoint returned HTTP 404 in the final follow-up probe.
    language = (station.get("language") or "").lower()
    languages = {x.strip() for x in language.split(",") if x.strip()}
    if "persian" not in languages:
        return None
    # Keep Persian-language services, not Dari/Afghan or mixed Arabic/English feeds.
    if languages.intersection({"dari", "arabic", "english", "french", "turkish", "armenian", "greek", "faroese"}):
        return None
    country = (station.get("country") or "").lower()
    country_code = (station.get("countrycode") or "").strip().lower()
    if country_code in {"af", "tj"} or "afghanistan" in country or "tajikistan" in country:
        return None
    name = (station.get("name") or "").strip()
    if not name or "english" in name.lower() or "tv" in name.lower():
        return None
    return {"name": name, "url": url, "country": station.get("country", ""),
            "language": language, "codec": station.get("codec", ""),
            "bitrate": station.get("bitrate", 0), "homepage": station.get("homepage", "")}

def validate(item):
    if "radio-varzesh" in item["url"].lower() and "ورزش" not in item["name"] and "varzesh" not in item["name"].lower():
        return {**item, "ok": False, "status": None, "detail": "station name does not match Sports stream slug"}
    req = Request(item["url"], headers=STREAM_HEADERS)
    try:
        with urlopen(req, timeout=18) as response:
            data = response.read(8192)
            content_type = response.headers.get("Content-Type", "").lower()
            head = data.lstrip(b"\xef\xbb\xbf\r\n \t")[:4096].decode("utf-8", "ignore")
            if response.status not in (200, 206) or len(data) <= 32:
                return {**item, "ok": False, "status": response.status, "detail": "empty/non-success response"}
            if "#EXTM3U" in head or "mpegurl" in content_type:
                ok = check_hls(item["url"], head)
                return {**item, "ok": ok, "status": response.status, "content_type": content_type,
                        "protocol": "HLS", "detail": "media segment received" if ok else "HLS manifest had no readable media segment"}
            audio_signature = data.startswith((b"ID3", b"\xff\xfb", b"\xff\xf3", b"\xff\xf2", b"OggS", b"fLaC"))
            audio_type = any(x in content_type for x in ("audio/", "mpeg", "aac", "ogg", "octet-stream"))
            ok = audio_type or audio_signature
            return {**item, "ok": ok, "status": response.status, "content_type": content_type,
                    "protocol": "direct-audio" if ok else "unknown",
                    "detail": "audio bytes received" if ok else "response is not recognized as audio"}
    except HTTPError as error:
        return {**item, "ok": False, "status": error.code, "detail": "HTTP error"}
    except Exception as error:
        return {**item, "ok": False, "status": None, "detail": type(error).__name__ + ": " + str(error)[:160]}

def main():
    if not PLAYLIST.exists():
        raise SystemExit("radio-candidates.m3u is missing")
    original = PLAYLIST.read_text(encoding="utf-8-sig")
    entries, pending = [], None
    for raw in original.splitlines():
        line = raw.strip()
        if line.startswith("#EXTINF"):
            pending = line
        elif line.startswith(("http://", "https://")) and pending:
            entries.append((pending, line))
            pending = None

    stations = {}
    errors = []
    for path in (
        "/bylanguage/persian?hidebroken=true&limit=500&order=clickcount&reverse=true",
        "/bycountrycodeexact/ir?hidebroken=true&limit=500&order=clickcount&reverse=true",
    ):
        try:
            for station in fetch_json(path):
                item = inspect_station(station)
                if item:
                    stations.setdefault(item["url"], item)
        except Exception as error:
            errors.append(path + " :: " + type(error).__name__ + ": " + str(error)[:160])

    # Remove entries known to be outside the requested Persian-only scope or
    # whose endpoint failed the post-build confirmation probe.
    excluded_names = (
        "رادیو مهر", "رادیو البلاد", "امبدد", "رادیو فرانسه فارسی",
        "رادیو صدای آمریکا", "رادیو عربی", "رادیو انگلیسی", "رادیو دری"
    )
    excluded_name_keys = tuple(norm(term) for term in excluded_names + (
        "embedded", "radio mehr", "radio al-bilad", "voa persian", "radio dari"
    ))
    def is_excluded_name(name):
        key = norm(name)
        return any(term and term in key for term in excluded_name_keys)

    filtered_entries = []
    for meta, url in entries:
        station_name = meta.split(",", 1)[-1].strip()
        if is_excluded_name(station_name) or "live02.rfi.fr" in url.lower():
            print("REMOVED OUT-OF-SCOPE/UNSTABLE RADIO:", station_name, url)
            continue
        filtered_entries.append((meta, url))
    entries = filtered_entries

    # Apply the same scope filter to newly discovered directory candidates,
    # including their Persian display-name aliases, before any stream probing.
    candidates = []
    excluded_candidates = []
    for item in stations.values():
        display_name = PERSIAN_NAME_MAP.get(item["name"].strip().lower(), item["name"].strip())
        if is_excluded_name(item["name"]) or is_excluded_name(display_name):
            excluded_candidates.append({"name": item["name"], "display_name": display_name, "url": item["url"]})
            print("SKIPPED OUT-OF-SCOPE RADIO CANDIDATE:", item["name"], item["url"])
            continue
        candidates.append(item)
    existing_items = [
        {"name": meta.split(",", 1)[-1].strip(), "url": url, "country": "existing playlist",
         "language": "curated"}
        for meta, url in entries
    ]
    with ThreadPoolExecutor(max_workers=20) as pool:
        results = list(pool.map(validate, candidates))
        existing_results = list(pool.map(validate, existing_items))
    good = [item for item in results if item["ok"]]
    retained_entries = []
    removed_existing = []
    for (meta, url), check in zip(entries, existing_results):
        if check["ok"]:
            retained_entries.append((meta, url))
            continue
        detail = (check.get("detail") or "").lower()
        status = check.get("status")
        # A failed probe is not proof that a station is dead. Preserve it on
        # DNS/timeouts, connection errors, server 5xx, or an HLS child/segment
        # that could not be fetched. Remove only definitive HTTP 4xx or a
        # successful response that is clearly not audio/HLS.
        transient = (
            status is None
            or (isinstance(status, int) and status >= 500)
            or any(token in detail for token in (
                "temporary failure", "name or service not known",
                "getaddrinfo failed", "timed out", "timeout",
                "connection reset", "connection refused",
                "network is unreachable", "no route to host",
                "hls manifest had no readable media segment",
            ))
        )
        if transient or (isinstance(status, int) and 400 <= status < 500 and status not in (404, 410)):
            retained_entries.append((meta, url))
            print("PRESERVED RADIO AFTER INCONCLUSIVE PROBE:", check["name"], url, detail)
        else:
            removed_existing.append({"name": check["name"], "url": url, "detail": check.get("detail", "")})
            print("REMOVED DEFINITIVELY UNPLAYABLE RADIO:", check["name"], url, check.get("detail", ""))
    entries = retained_entries

    seen_urls = {url.strip().lower() for _, url in entries}
    seen_names = {norm(meta.split(",", 1)[-1]) for meta, _ in entries}
    added = 0
    for item in good:
        english_name = item["name"].strip()
        persian_name = PERSIAN_NAME_MAP.get(english_name.lower(), english_name)
        name_key = norm(persian_name)
        url_key = item["url"].strip().lower()
        if url_key in seen_urls or (name_key and name_key in seen_names):
            continue
        country = (item.get("country") or "").lower()
        official_national_names = {
            norm(name) for name in (
                "رادیو ایران", "رادیو پیام", "رادیو جوان", "رادیو فرهنگ",
                "رادیو ورزش", "رادیو تهران", "رادیو اقتصاد", "رادیو سلامت",
                "رادیو صبا", "رادیو گفت‌وگو", "رادیو نمایش", "رادیو قرآن",
                "رادیو معارف", "رادیو زیارت", "رادیو ترتیل", "رادیو آوا",
                "رادیو تلاوت",
            )
        }
        if "iran" in country and norm(persian_name) in official_national_names:
            group = "ایران / شبکه‌های سراسری رادیو"
        elif "iran" in country:
            group = "رادیوهای فارسی مستقل"
        else:
            group = "رادیو فارسی خارج از ایران / بین‌المللی"
        entries.append((f'#EXTINF:-1 group-title="{group}",{persian_name}', item["url"]))
        seen_urls.add(url_key)
        if name_key:
            seen_names.add(name_key)
        added += 1

    # Final structural dedupe protects the bundled M3U from duplicate entries.
    final_entries, final_urls, final_names = [], set(), set()
    for meta, url in entries:
        url_key = url.strip().lower()
        name_key = norm(meta.split(",", 1)[-1])
        if url_key in final_urls or (name_key and name_key in final_names):
            continue
        final_urls.add(url_key)
        if name_key:
            final_names.add(name_key)
        final_entries.append((meta, url))

    PLAYLIST.write_text("#EXTM3U\n" + "\n".join(
        line for meta, url in final_entries for line in (meta, url)
    ) + "\n", encoding="utf-8")

    def group_for_meta(meta):
        match = re.search(r'group-title="([^"]*)"', meta, re.I)
        return match.group(1).strip() if match else ""

    group_counts = {}
    ungrouped_names = []
    for meta, _url in final_entries:
        group = group_for_meta(meta)
        if group:
            group_counts[group] = group_counts.get(group, 0) + 1
        else:
            ungrouped_names.append(meta.split(",", 1)[-1].strip())

    report = {
        "checked_at_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "directory_candidates": len(candidates),
        "excluded_candidates": excluded_candidates,
        "passed": len(good),
        "added_to_bundle": added,
        "final_playlist_entries": len(final_entries),
        "group_counts": group_counts,
        "ungrouped_entry_count": len(ungrouped_names),
        "ungrouped_entries": ungrouped_names,
        "failed_or_unverified": len(results) - len(good),
        "existing_playlist_checked": len(existing_results),
        "existing_playlist_removed": removed_existing,
        "api_errors": errors,
        "results": results,
    }
    REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"PERSIAN RADIO DIRECTORY: {len(good)}/{len(results)} streams validated; {added} added; final playlist {len(final_entries)} stations.")
    print("RADIO GROUP COUNTS:", json.dumps(group_counts, ensure_ascii=False, sort_keys=True))
    print("RADIO UNGROUPED ENTRIES:", json.dumps(ungrouped_names, ensure_ascii=False))
    if errors:
        for error in errors:
            print("DIRECTORY WARNING:", error)

if __name__ == "__main__":
    main()
