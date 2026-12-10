#!/usr/bin/env python3
"""Fetch and segment-validate official IranSeda live radio streams at build time."""
from concurrent.futures import ThreadPoolExecutor, as_completed
from html import unescape
from pathlib import Path
from urllib.parse import urljoin
from urllib.request import Request, urlopen
import json, os, re, socket, subprocess, sys, tempfile, time, io
from urllib.error import HTTPError

# Prefer a Chrome-impersonating HTTP client for IranSeda pages and HLS checks.
# Install into an isolated directory and add it explicitly to sys.path: this avoids
# runner/user-site mismatches where pip succeeds but the running interpreter cannot import it.
try:
    from curl_cffi import requests as _browser_requests
    print("IRANSEDA HTTP CLIENT: curl_cffi Chrome impersonation available", flush=True)
except Exception:
    try:
        _curl_target = tempfile.mkdtemp(prefix="iranseda-curl-cffi-")
        _pip = subprocess.run(
            [sys.executable, "-m", "pip", "install", "--disable-pip-version-check",
             "--no-warn-script-location", "--target", _curl_target, "curl_cffi"],
            check=True, timeout=180, capture_output=True, text=True,
        )
        sys.path.insert(0, _curl_target)
        from curl_cffi import requests as _browser_requests
        print(f"IRANSEDA HTTP CLIENT: curl_cffi installed in isolated target; Chrome impersonation enabled ({_curl_target})", flush=True)
    except Exception as exc:
        _browser_requests = None
        _detail = ""
        if isinstance(exc, subprocess.CalledProcessError):
            _detail = (exc.stderr or exc.stdout or "")[-500:].replace("\\n", " ")
        print(f"IRANSEDA HTTP CLIENT WARNING: curl_cffi unavailable; using urllib fallback ({type(exc).__name__}: {str(exc)[:140]} {_detail})", flush=True)


# If the runner's recursive DNS is unavailable, bootstrap A records through
# DNS-over-HTTPS using a pinned resolver IP. The original hostname is retained
# for HTTPS SNI and certificate validation; only the TCP destination is pinned.
_ORIGINAL_GETADDRINFO = socket.getaddrinfo
_DOH_CACHE = {}

def _doh_ipv4(host):
    now = time.time()
    cached = _DOH_CACHE.get(host)
    if cached and cached[0] > now:
        return cached[1]
    endpoints = (
        ("dns.google", "8.8.8.8"),
        ("cloudflare-dns.com", "1.1.1.1"),
    )
    for doh_host, doh_ip in endpoints:
        url = f"https://{doh_host}/resolve?name={host}&type=A"
        try:
            proc = subprocess.run(
                ["curl", "-fsS", "--connect-timeout", "4", "--max-time", "8",
                 "--resolve", f"{doh_host}:443:{doh_ip}", url],
                check=True, capture_output=True, text=True, timeout=10,
            )
            payload = json.loads(proc.stdout)
            addresses = [
                row["data"] for row in payload.get("Answer", [])
                if row.get("type") == 1 and re.fullmatch(r"(?:\d{1,3}\.){3}\d{1,3}", row.get("data", ""))
            ]
            if addresses:
                _DOH_CACHE[host] = (now + 300, addresses)
                print(f"DNS-OVER-HTTPS RESOLVED {host}: {', '.join(addresses)} via {doh_host}", flush=True)
                return addresses
        except Exception as exc:
            print(f"DNS-OVER-HTTPS ERROR {doh_host} for {host}: {type(exc).__name__}: {str(exc)[:120]}", flush=True)
    return []

def _getaddrinfo_with_doh(host, port, *args, **kwargs):
    try:
        return _ORIGINAL_GETADDRINFO(host, port, *args, **kwargs)
    except socket.gaierror:
        normalized = str(host).rstrip(".").lower()
        if not (normalized == "iranseda.ir" or normalized.endswith(".iranseda.ir")):
            raise
        addresses = _doh_ipv4(normalized)
        if not addresses:
            raise
        results = []
        for address in addresses:
            results.extend(_ORIGINAL_GETADDRINFO(address, port, *args, **kwargs))
        return results

socket.getaddrinfo = _getaddrinfo_with_doh

BASE = "https://radio.iranseda.ir"
PLAYER = "https://player.iranseda.ir"
PLAYLIST = Path("patch/radio-candidates.m3u")
DIRECTORY_FAILURES = set()
PROVINCIAL_SLUG_FALLBACKS = {
    # Additional official provincial slug candidates. These are never added
    # to the playlist unless the HLS manifest and a real media segment pass.
    "501": ("radio-alborz", "radio-karaj"),
    "504": ("radio-yazd",),
    "507": ("radio-golestan", "radio-gorgan", "radio-golestan-ostan"),
    "508": ("radio-azarbayjan-gharbe", "radio-azarbaijan-gharbe", "radio-azarbayjanqarbi", "radio-azarbaijanqarbi", "radio-azargharb", "radio-urmia", "radio-orumiyeh"),
    "509": ("radio-azarbayjanesharghi", "radio-azarbaijanesharghi", "radio-azarsharghi", "radio-azarbaijan-sharghi", "radio-tabriz"),
    "510": ("radio-ardabil", "radio-ardebil", "radio-ardabeel", "radio-ardabil-ostan"),
    # Candidate-only spellings for the official Chaharmahal & Bakhtiari station.
    "506": ("radio-shahrekord", "radio-shahrekord-bakhtiari", "radio-chaharmahal", "radio-chaharmahal-bakhtiari", "radio-bakhtiari"),
    "513": ("radio-kerman",),
    "516": ("radio-qom", "radio-ghom"),
    "519": ("radio-zanjan",),
    "505": ("radio-mazandaran", "radio-sari"),
    "511": ("radio-kermanshah", "radio-kermanshahi"),
    "512": ("radio-ilam", "radio-ilaam", "radio-ilam-ostan"),
    "522": ("radio-yasuj", "radio-yasouj", "radio-kohgiluyeh", "radio-kohgiluyeh-boyerahmad", "radio-boyerahmad"),
    "523": ("radio-bushehr", "radio-boushehr", "radio-boshehr"),
    "533": ("radio-qazvin",),
    "502": ("radio-khuzestan", "radio-khozestan", "radio-ahvaz"),
    "520": ("radio-semnan", "radio-semnan-ostan"),
    "523": ("radio-bushehr", "radio-boushehr", "radio-boshehr"),
    "525": ("radio-esfahan", "radio-isfahan"),
    "526": ("radio-lorestan", "radio-khoramabad", "radio-lorestan-ostan"),
    # Candidate-only probe for official provincial Radio Abadan (channel 527).
    "527": ("radio-abadan",),
    "536": ("radio-marivan", "radio-mariwan", "radio-kurdistan-marivan"),
    "537": ("radio-maragheh", "radio-maragha", "radio-maraghe"),
    "538": ("radio-zabol", "radio-zahedan", "radio-sistanobaluchestan"),
    "515": ("radio-gilan", "radio-guilan"),
    # Extra official directory variants for four provincial stations that
    # were still unresolved after the previous bounded discovery run.
    "530": ("radio-khorasanshomali", "radio-khorasan-shomali", "radio-atrak", "radio-bojnourd"),
    "535": ("radio-kashan", "radio-kashan-ostan"),
    "536": ("radio-marivan", "radio-mariwan", "radio-kurdistan-marivan"),
    "502": ("radio-khuzestan", "radio-khozestan", "radio-ahvaz"),
    "520": ("radio-semnan", "radio-semnan-ostan"),
    "525": ("radio-esfahan", "radio-isfahan"),
    "521": ("radio-kish", "radio-kishisland"),
    "529": ("radio-khorasanejonubi", "radio-khorasan-jonubi", "radio-birjand", "radio-khorasan-jonubi-ostan"),
    "531": ("radio-mahabad",),
    # Additional provincial slugs for stations that were listed but not
    # discoverable from their IranSeda player pages in the last run.
    "503": ("radio-kordestan", "radio-kurdistan", "radio-sanandaj"),
    "514": ("radio-khalijfars", "radio-khalijefars", "radio-hormozgan", "radio-bandarabbas"),
    "524": ("radio-fars",),
    "517": ("radio-markazi", "radio-arak"),
    "518": ("radio-hamedan", "radio-hamadan"),
    "528": ("radio-khorasanrazavi", "radio-khorasan-razavi", "radio-mashhad"),
    "532": ("radio-sistanobaluchestan", "radio-sistan", "radio-zahedan", "radio-sistan-va-baluchestan", "radio-sistan-baluchestan", "radio-sistan-baloochestan", "radio-baluchestan", "radio-baluchistan"),
}
PROVINCIAL_URL_FALLBACKS = {
    "503": ("http://cdn1.live.irib.ir:1935/e-radio/r-kordestan.stream/playlist.m3u8",),
    "505": ("http://cdn1.live.irib.ir:1935/e-radio/r-sari.stream/playlist.m3u8",),
    "524": ("http://cdn1.live.irib.ir:1935/e-radio/r-fars.stream/playlist.m3u8",),
    # Legacy official Sistan & Baluchestan endpoint; candidate only until a
    # manifest and an actual media segment are both received successfully.
    "532": ("http://altcdn.iranseda.ir:1935/channel-live/smil:r-zahedan/playlist.m3u8",),
}
# Alternate official Telewebion radio HLS feeds. They are candidates only:
# none enters the playlist unless the manifest and a real media segment pass.
NATIONAL_URL_FALLBACKS = {
    "11": ("https://ncdn.telewebion.ir/radioiran/live/playlist.m3u8",),
    "12": ("https://ncdn.telewebion.ir/radiopayam/live/playlist.m3u8",),
    "13": (
        "https://ncdn.telewebion.ir/radiojavan/live/playlist.m3u8",
        "http://s1.cdn1.iranseda.ir:1935/liveedge/radio-javan/playlist.m3u8",
    ),
    "14": ("https://ncdn.telewebion.ir/radiomaaref/live/playlist.m3u8",),
    "15": ("https://ncdn.telewebion.ir/radioquran/live/playlist.m3u8",),
    "16": (
        "https://ncdn.telewebion.ir/radiofarhang/live/playlist.m3u8",
        "https://cdnw.telewebion.com/radiofarhang/live/playlist.m3u8",
        "http://s0.cdn1.iranseda.ir:1935/liveedge/radio-farhang/playlist.m3u8",
    ),
    "22": (
        "https://ncdn.telewebion.ir/radionamayesh/live/playlist.m3u8",
        "https://cdnw.telewebion.com/radionamayesh/live/playlist.m3u8",
        "http://s1.cdn3.iranseda.ir:1935/liveedge/radio-namayesh/playlist.m3u8",
    ),
    "28": (
        "https://ncdn.telewebion.ir/radiotelavat/live/playlist.m3u8",
        "https://cdnw.telewebion.com/radiotelavat/live/playlist.m3u8",
    ),
    "17": ("https://ncdn.telewebion.ir/radiosalamat/live/playlist.m3u8",),
    "18": ("https://ncdn.telewebion.ir/radiovarzesh/live/playlist.m3u8",),
    "19": ("https://ncdn.telewebion.ir/radioeghtesad/live/playlist.m3u8",),
    "20": ("https://ncdn.telewebion.ir/radiotehran/live/playlist.m3u8",),
    "21": ("https://ncdn.telewebion.ir/radioava/live/playlist.m3u8",),
    "23": ("https://ncdn.telewebion.ir/radiosaba/live/playlist.m3u8",),
    # Candidate-only Telewebion naming pattern for Radio Khabar; validate before use.
    "26": (
        "https://ncdn.telewebion.ir/radiokhabar/live/playlist.m3u8",
        "https://cdnw.telewebion.com/radiokhabar/live/playlist.m3u8",
    ),
    "29": (
        "https://ncdn.telewebion.ir/radiogoftogoo/live/playlist.m3u8",
        "http://s2.cdn3.iranseda.ir:1935/liveedge/radio-goftego/playlist.m3u8",
    ),
    "101": ("https://ncdn.telewebion.ir/radiotartil/live/playlist.m3u8",),
    "203": ("https://ncdn.telewebion.ir/radioziarat/live/playlist.m3u8",),
}
# Official IranSeda national HLS slugs. These are probed before the
# Telewebion alternatives; a station is accepted only after a real segment
# is fetched successfully.
NATIONAL_SLUG_FALLBACKS = {
    "11": ("radio-iran",),
    "16": ("radio-farhang",),
    "21": ("radio-avaa", "radio-ava"),
    "22": ("radio-namayesh",),
    "28": ("radio-telavat", "radio-talavat", "radio-tilavat"),
    "26": ("radio-khabar",),
    "29": ("radio-goftogoo", "radio-goft-o-goo", "radio-goftogou"),
    "203": ("radio-ziarat",),
    "720": ("radio-varzesh-banovan", "radio-varzeshbanovan", "radio-varzesh-banoovan", "radio-varzesh-zanan"),
    "23": ("radio-saba",),
    "26": ("radio-khabar",),
    "12": ("radio-payam",),
    "13": ("radio-javan",),
    "14": ("radio-maaref",),
    "15": ("radio-quran",),
    "17": ("radio-salamat",),
    "20": ("radio-tehran",),
    "18": ("radio-varzesh",),
    "101": ("radio-tartil",),
}
CDN_HOSTS = ("s0cdn1", "s1cdn3", "s2cdn3", "s3cdn1", "s4cdn3", "s6cdn3")
FALLBACK_SLUGS = {slug for variants in PROVINCIAL_SLUG_FALLBACKS.values() for slug in variants}

PROVINCIAL_CHANNELS = [
    ("501", "البرز"), ("502", "خوزستان"), ("503", "کردستان"),
    ("504", "یزد"), ("505", "مازندران"), ("506", "چهارمحال و بختیاری"),
    ("507", "گلستان"), ("508", "آذربایجان غربی"), ("509", "آذربایجان شرقی"),
    ("510", "اردبیل"), ("511", "کرمانشاه"), ("512", "ایلام"),
    ("513", "کرمان"), ("514", "خلیج فارس"), ("515", "گیلان"),
    ("516", "قم"), ("517", "مرکزی"), ("518", "همدان"),
    ("519", "زنجان"), ("520", "سمنان"), ("521", "کیش"),
    ("522", "کهگیلویه و بویراحمد"), ("523", "بوشهر"), ("524", "فارس"),
    ("525", "اصفهان"), ("526", "لرستان"), ("527", "آبادان"),
    ("528", "خراسان رضوی"), ("529", "خراسان جنوبی"), ("530", "خراسان شمالی"),
    ("531", "مهاباد"), ("532", "سیستان و بلوچستان"), ("533", "قزوین"),
    ("535", "کاشان"), ("536", "مریوان"), ("537", "مراغه"), ("538", "زابل"),
]
CORE_PROVINCIAL_IDS = {
    "501", "502", "503", "504", "505", "506", "507", "508", "509", "510",
    "506", "511", "512", "513", "514", "515", "516", "517", "518", "519", "520",
    "522", "523", "524", "525", "526", "528", "529", "530", "532", "533",
}

HEADERS = {
    "User-Agent": "Mozilla/5.0 (Linux; Android 11) SALAR-TV/1.0",
    "Accept": "application/vnd.apple.mpegurl,application/x-mpegURL,*/*",
}

def get(url, timeout=6, limit=512*1024, attempts=1):
    last_error = None
    for attempt in range(max(1, attempts)):
        try:
            if _browser_requests is not None:
                host = re.sub(r"^https?://", "", url).split("/", 1)[0].split(":", 1)[0].lower()
                is_page = host in {"radio.iranseda.ir", "player.iranseda.ir", "www.iranseda.ir", "iranseda.ir"}
                headers = {
                    "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
                    "Accept-Language": "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7",
                    "Cache-Control": "no-cache",
                    "Pragma": "no-cache",
                }
                if is_page:
                    headers.update({                        "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
                        "Sec-Fetch-Dest": "document",
                        "Sec-Fetch-Mode": "navigate",
                        "Sec-Fetch-Site": "same-origin",
                        "Upgrade-Insecure-Requests": "1",
                        "Referer": "https://" + host + "/",
                    })
                else:
                    headers["Accept"] = "application/vnd.apple.mpegurl,application/x-mpegURL,*/*"
                response = _browser_requests.get(
                    url, headers=headers, timeout=max(8, timeout), impersonate="chrome",
                    allow_redirects=True,
                )
                status = response.status_code
                raw = response.content[:limit]
                if status >= 400:
                    raise HTTPError(url, status, f"HTTP {status}", response.headers, io.BytesIO(raw))
                body = raw.decode("utf-8", "replace")
            else:
                req = Request(url, headers={**HEADERS, "Cache-Control": "no-cache"})
                with urlopen(req, timeout=max(8, timeout)) as r:
                    status = r.status
                    body = r.read(limit).decode("utf-8", "replace")
            if body.strip() or attempt == max(1, attempts) - 1:
                return status, body
            last_error = RuntimeError("empty response body")
        except Exception as exc:
            last_error = exc
        if attempt + 1 < max(1, attempts):
            time.sleep(min(2.0 * (attempt + 1), 6.0))
    raise last_error or RuntimeError("request failed")

def clean(s):
    return re.sub(r"\s+", " ", unescape(re.sub(r"<[^>]+>", " ", s or ""))).strip()

def parse_channels(kind):
    url = f"{BASE}/radiolist/?VALID=TRUE&t={kind}"
    # Retry the directory endpoint: a temporary DNS failure must not turn
    # into an empty discovery result or cause previously verified stations
    # to be discarded.
    try:
        _, page = get(url, timeout=6, attempts=2)
    except Exception as exc:
        page = ""
        DIRECTORY_FAILURES.add(kind)
        print(f"IRANSEDA DIRECTORY RETRIES EXHAUSTED {kind}: {type(exc).__name__}: {exc}", flush=True)

    # IranSeda stores the channel ID and its title inside the same article.
    # Pair them within that article; never zip page-wide IDs and headings.
    provincial_names = {
        norm_name for norm_name in (
            "البرز", "خوزستان", "کردستان", "یزد", "مازندران",
            "چهارمحال و بختیاری", "گلستان", "آذربایجان غربی",
            "آذربایجان شرقی", "اردبیل", "کرمانشاه", "ایلام", "کرمان",
            "خلیج فارس", "گیلان", "قم", "مرکزی", "همدان", "زنجان",
            "سمنان", "کیش", "کهگیلویه و بویراحمد", "بوشهر", "فارس",
            "اصفهان", "لرستان", "آبادان", "خراسان رضوی",
            "خراسان جنوبی", "خراسان شمالی", "مهاباد", "سیستان و بلوچستان",
            "قزوین", "کاشان", "مریوان", "مراغه", "زابل"
        )
    }

    out, seen = [], set()
    articles = re.split(r'<article\s+class=["\']col-plus-lg-4', page, flags=re.I)
    for article in articles[1:]:
        id_match = re.search(
            r'live/\?VALID=TRUE&amp;ch=(\d+)|live/\?VALID=TRUE&ch=(\d+)',
            article, re.I
        )
        if not id_match:
            continue
        ch = next((value for value in id_match.groups() if value), None)
        title_match = re.search(r'<h4\b[^>]*>(.*?)</h4>', article, re.I | re.S)
        name = clean(title_match.group(1)) if title_match else ""
        if not name:
            image = re.search(r'<img\b[^>]*alt=["\']([^"\']+)["\']', article, re.I)
            name = clean(image.group(1)) if image else ""
        name = re.sub(r"^رادیو\s*", "", name).strip()
        key = norm(name)
        if not ch or not name or ch in seen:
            continue
        if kind == "radio" and any(token in key for token in (
            "عربی", "انگلیسی", "دری", "اردو", "ترکی", "آذری", "ترکمنی", "روسی", "فرانسوی"
        )):
            continue
        is_provincial = key in provincial_names
        if (kind == "ostani") != is_provincial:
            continue
        seen.add(ch)
        out.append((ch, "رادیو " + name))

    if kind == "ostani":
        known = {ch for ch, _ in out}
        # Static official IDs keep the provincial directory complete when
        # IranSeda returns an empty/partial listing to the build runner.
        for ch, name in PROVINCIAL_CHANNELS:
            if ch not in known:
                out.append((ch, "رادیو " + name))
    else:
        # If the directory is temporarily unreachable, probe known official
        # station IDs through the existing IranSeda CDN and Telewebion
        # fallbacks. These candidates are still excluded unless a real audio
        # segment passes validation below.
        national_fallback = [
            ("11", "رادیو ایران"), ("12", "رادیو پیام"),
            ("13", "رادیو جوان"), ("14", "رادیو معارف"),
            ("15", "رادیو قرآن"), ("16", "رادیو فرهنگ"),
            ("17", "رادیو سلامت"), ("18", "رادیو ورزش"),
            ("19", "رادیو اقتصاد"), ("20", "رادیو تهران"),
            ("21", "رادیو آوا"), ("22", "رادیو نمایش"),
            ("23", "رادیو صبا"), ("26", "رادیو خبر"),
            ("29", "رادیو گفت‌وگو"), ("101", "رادیو ترتیل"),
            ("203", "رادیو زیارت"), ("2001", "رادیو برون‌مرزی"),
            # Keep the older 901 directory ID as a separate candidate until
            # both public channel pages have passed full HLS segment validation.
            ("901", "رادیو برون‌مرزی"),
        ]
        known = {ch for ch, _ in out}
        for ch, name in national_fallback:
            if ch not in known:
                out.append((ch, name))
        # Radio Nama are video feeds, not audio-only stations.
        out = [(ch, name) for ch, name in out
               if name.strip() != "رادیو نما" and not any(x in name for x in ("رادیو عربی", "رادیو انگلیسی", "رادیو دری"))]
    if not out:
        print(f"IRANSEDA PARSE DEBUG {kind}: article_cards={max(0, len(articles)-1)}, page_bytes={len(page.encode('utf-8'))}")
    return out

def stream_candidates(channel):
    ch, _ = channel
    found = []
    if str(ch) == "511":
        # Do not use the shared player-page fallback for Kermanshah: it can
        # return Kerman's stream. Resolve only the official provincial page.
        page_urls = ["https://kermanshah.irib.ir/liveradio", "http://kermanshah.irib.ir/liveradio"]
    elif str(ch) == "533":
        # IranSeda's channel page is intermittently blank for Qazvin.
        # These are the official Qazvin IRIB radio live pages referenced by
        # the provincial broadcaster; extract the actual media URL from them.
        page_urls = [
            "https://qazvin.irib.ir/radio/live",
            "https://sepehr.irib.ir/live/rn-qazvin",
            "http://qazvin.irib.ir/radio/live",
        ]
    else:
        page_urls = [
            f"{BASE}/live/?VALID=TRUE&ch={ch}",
            f"https://www.iranseda.ir/live/?VALID=TRUE&ch={ch}",
            f"{PLAYER}/live-player/?VALID=TRUE&CH={ch}",
        ]
    for url in page_urls:
        try:
            _, page = get(url, timeout=6,
                          limit=256*1024, attempts=1)
            # Attribute order differs between station pages.
            for tag in re.findall(r"<meta\b[^>]*>", page, re.I):
                if not re.search(r'(?:property|name)\s*=\s*["\']og:video:url["\']', tag, re.I):
                    continue
                m = re.search(r'content\s*=\s*["\']([^"\']+)', tag, re.I)
                if m:
                    candidate = unescape(m.group(1)).replace(r"\/", "/").strip()
                    candidate = urljoin(url, candidate)
                    if candidate.startswith(("http://", "https://")) and candidate not in found:
                        found.append(candidate)
            # Some pages expose HLS in an embedded player object instead.
            for raw in re.findall(r'https?:(?:\/\/)[^"\'\s<>]+?\.(?:m3u8|mp3|aac)(?:\?[^"\'\s<>]*)?', page, re.I):
                candidate = unescape(raw).replace(r"\/", "/")
                if candidate not in found:
                    found.append(candidate)
            # Kermanshah's official legacy player may expose a relative media
            # URL inside a source/src/data attribute.
            for raw in re.findall(r'["\']([^"\']+\.(?:m3u8|mp3|aac)(?:\?[^"\']*)?)["\']', page, re.I):
                candidate = urljoin(url, unescape(raw).replace(r"\/", "/"))
                if candidate.startswith(("http://", "https://")) and candidate not in found:
                    found.append(candidate)
        except Exception:
            pass
    # A known bad generic player-page fallback once mapped Kermanshah to
    # Kerman. Probe station-specific official CDN slugs for that channel ID.
    # Probe every slug spelling across all CDN edges for the four unresolved
    # stations. The targeted probe budget below is sized to cover this matrix.
    # For other stations, retain the bounded host-major order.
    provincial_slugs = PROVINCIAL_SLUG_FALLBACKS.get(str(ch), ())
    if str(ch) in {"506", "510", "536", "537", "532"}:
        provincial_routes = (
            (host, slug) for slug in provincial_slugs for host in CDN_HOSTS
        )
    else:
        provincial_routes = (
            (host, slug) for host in CDN_HOSTS for slug in provincial_slugs
        )
    for host, slug in provincial_routes:
        candidate = f"https://{host}.iranseda.ir/liveedgeprovincial/{slug}/playlist.m3u8"
        if candidate not in found:
            found.append(candidate)
    # Probe the official national CDN slugs for stations whose player page
    # omits og:video:url. These remain candidates until media-segment validation.
    for host in CDN_HOSTS:
        for slug in NATIONAL_SLUG_FALLBACKS.get(str(ch), ()):
            candidate = f"https://{host}.iranseda.ir/liveedge/{slug}/playlist.m3u8"
            if candidate not in found:
                found.append(candidate)
    # Ardabil has an alternate official liveedge route in addition to the
    # provincial CDN namespace; keep it as a candidate until segment-tested.
    if str(ch) == "510":
        for host in CDN_HOSTS:
            candidate = f"https://{host}.iranseda.ir/liveedge/radio-ardabil/playlist.m3u8"
            if candidate not in found:
                found.append(candidate)
    # Radio Eghtesad has a published IranSeda channel ID (19), but its
    # player page intermittently omits the media tag. Probe its official
    # national CDN slug, then require a real playlist segment before use.
    if str(ch) == "19":
        for host in CDN_HOSTS:
            candidate = f"https://{host}.iranseda.ir/liveedge/radio-eghtesad/playlist.m3u8"
            if candidate not in found:
                found.append(candidate)
    for candidate in PROVINCIAL_URL_FALLBACKS.get(str(ch), ()):
        if candidate not in found:
            found.append(candidate)
    for candidate in NATIONAL_URL_FALLBACKS.get(str(ch), ()):
        if candidate not in found:
            found.append(candidate)
    return found


def probe_exception_result(exc):
    # Timeouts, DNS errors, rate limits, auth blocks and server errors are
    # inconclusive; they are not evidence that an existing station is dead.
    if isinstance(exc, HTTPError) and exc.code in (404, 410):
        return False
    return None


def direct_audio_has_media(url, timeout=3):
    try:
        req = Request(url, headers=HEADERS)
        with urlopen(req, timeout=timeout) as response:
            data = response.read(8192)
            content_type = response.headers.get("Content-Type", "").lower()
            signature = data.startswith((b"ID3", b"\\xff\\xfb", b"\\xff\\xf3", b"\\xff\\xf2", b"OggS", b"fLaC", b"RIFF"))
            return response.status in (200, 206) and bool(data) and (
                content_type.startswith("audio/") or any(x in content_type for x in ("mpeg", "aac", "ogg")) or signature
            )
    except Exception as exc:
        return probe_exception_result(exc)

def quick_get(url, limit=8192, timeout=5):
    # Reuse the browser-impersonating client and DNS-over-HTTPS fallback used
    # by page discovery. urllib-only probes were producing false inconclusive
    # results on the GitHub runner even when the official page client worked.
    return get(url, timeout=timeout, limit=limit, attempts=1)

def quick_playlist_has_media(url):
    inconclusive = False
    try:
        status, body = quick_get(url)
        if status not in (200, 206) or "#EXTM3U" not in body[:4096]:
            return False
        rows = [x.strip() for x in body.splitlines() if x.strip()]
        targets = []
        for i, row in enumerate(rows):
            if row.startswith("#EXT-X-STREAM-INF:"):
                nxt = next((x for x in rows[i+1:] if not x.startswith("#")), None)
                if nxt:                    targets.append(urljoin(url, nxt))
        if not targets:
            targets = [url]
        # Try more than one rendition: one stale edge/variant must not make
        # an otherwise live radio station appear unavailable.
        for target in targets[:3]:
            try:
                _, child = quick_get(target, timeout=5)
                if "#EXTM3U" not in child[:4096]:
                    return False
                lines = [x.strip() for x in child.splitlines() if x.strip()]
                seg = None
                for i, row in enumerate(lines):
                    if row.startswith("#EXTINF:"):
                        seg = next((x for x in lines[i+1:] if not x.startswith("#")), None)
                        if seg:
                            break
                if not seg:
                    return False
                segment_status, segment_body = get(
                    urljoin(target, seg), timeout=5, limit=2048, attempts=1
                )
                return segment_status in (200, 206) and bool(segment_body)
            except Exception as exc:
                print(f"RADIO CHILD REQUEST ERROR {target} | {type(exc).__name__}: {str(exc)[:180]}", flush=True)
                result = probe_exception_result(exc)
                if result is False:
                    return False
                inconclusive = True
        return None if inconclusive else False
    except Exception as exc:
        print(f"RADIO PLAYLIST REQUEST ERROR {url} | {type(exc).__name__}: {str(exc)[:180]}", flush=True)
        return probe_exception_result(exc)

def quick_validate(url):
    # Fast bounded validation for build-time discovery and legacy cleanup.
    if ".m3u8" in url.lower():
        return quick_playlist_has_media(url)
    return direct_audio_has_media(url, timeout=5)

def playlist_has_media(url):
    try:
        status, body = get(url, timeout=14, limit=8192)
        if status not in (200, 206):
            return False
        if "#EXTM3U" not in body[:4096]:
            return direct_audio_has_media(url)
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

def station_identity(name):
    # Strip only known location annotations; never use substring matching,
    # because "کرمان" is a prefix of "کرمانشاه".
    value = clean(name)
    value = re.sub(
        r"\s*[（(](?:تبریز|گیلان|مشهد|ارومیه|اردبیل|کرمانشاه|زابل|مهاباد|کیش|آبادان|کاشان)[）)]$",
        "",
        value,
    )
    return norm(value)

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
    directory_unavailable = set()
    for kind in ("radio", "ostani"):
        try:
            parsed = parse_channels(kind)
            if not parsed or kind in DIRECTORY_FAILURES:
                directory_unavailable.add(kind)
            fetched.extend((kind, ch, name) for ch, name in parsed)
        except Exception as e:
            directory_unavailable.add(kind)
            print(f"IRANSEDA LIST WARNING {kind}: {type(e).__name__}: {e}", flush=True)

    # Keep one entry per channel ID/name, then fetch and test streams concurrently.
    unique = {}
    for kind, ch, name in fetched:
        unique[(kind, ch)] = (kind, ch, name)
    def inspect(item):
        kind, ch, name = item
        candidates = []
        for url in stream_candidates((ch, name)):
            lower_url = url.lower()
            # Reject known cross-station mappings before probing any endpoint.
            if "radio-varzesh" in lower_url and "ورزش" not in name:
                print(f"REJECT IDENTITY MISMATCH {name} :: {url}")
                continue
            # The women's sports station must not silently map to the general
            # Radio Varzesh feed; accept only explicitly women-specific slugs.
            if str(ch) == "720" and "radio-varzesh" in lower_url and not any(
                token in lower_url for token in ("banovan", "banoovan", "zanan")
            ):
                print(f"REJECT IDENTITY MISMATCH {name} :: {url}")
                continue
            # The Radio Khabar ID must not accept the special-events feed.
            if str(ch) == "26" and "radio-monasebati" in lower_url:
                print(f"REJECT IDENTITY MISMATCH {name} :: {url}")
                continue
            if "کرمانشاه" in name and "/radio-kerman/playlist.m3u8" in lower_url:
                print(f"REJECT KERMANSHAH/KERMAN MISMATCH {name} :: {url}")
                continue
            candidates.append(url)

        # Sequential bounded probing avoids nested pools and orphaned sockets.
        # Keep normal stations fast, but allow unresolved core provincial
        # and national stations to try several official CDN host/slug variants.
        # Target the five stations still unresolved in the latest report.
        # The previous retry set was stale: it omitted Ardabil and Chaharmahal
        # while spending extra time on stations already verified in run 838.
        # Keep the extended retry set synchronized with the exact seven
        # unresolved IDs from the latest run report; do not spend retries on
        # stations already verified in that report.
        extended_ids = {"26", "29", "502", "536", "537", "532", "720"}
        probe_budget = 48 if str(ch) in extended_ids else (36 if str(ch) in {"28", "508", "514", "526", "538"} else (12 if str(ch) == "502" else (8 if str(ch) in {"520", "525"} else (6 if str(ch) in {"503", "507", "524", "23"} else 4))))
        candidates = candidates[:probe_budget]
        # Allow enough time to attempt the complete official CDN/slug matrix.
        # Timeouts and DNS/provider errors remain inconclusive, never dead-feed proof.
        station_deadline = time.monotonic() + (180 if str(ch) in extended_ids else (60 if str(ch) in {"28", "508", "514", "526", "538"} else 12))
        for index, url in enumerate(candidates, 1):
            if time.monotonic() >= station_deadline:
                print(f"RADIO PROBE BUDGET EXHAUSTED {kind} {name} (channel {ch}); tried {index-1}/{len(candidates)}", flush=True)
                break
            print(f"PROBING {kind} {name} ({index}/{len(candidates)})", flush=True)
            try:
                probe_result = quick_validate(url)
                if probe_result is True:
                    print(f"VERIFIED {kind} {name} | {url}", flush=True)
                    return kind, ch, name, url
                if probe_result is None:
                    print(f"INCONCLUSIVE NETWORK PROBE {name} | {url}", flush=True)
            except Exception as exc:
                print(f"RADIO PROBE ERROR {name} | {url} | {type(exc).__name__}: {str(exc)[:100]}", flush=True)
        print(f"UNVERIFIED {kind} {name} (channel {ch})", flush=True)
        return kind, ch, name, None

    print(f"IRANSEDA DISCOVERY START: {len(unique)} stations", flush=True)
    with ThreadPoolExecutor(max_workers=12) as pool:
        results = list(pool.map(inspect, unique.values()))
    print("IRANSEDA DISCOVERY COMPLETE; checking existing playlist entries", flush=True)

    added = replaced = failed = 0
    verified_keys = {norm(name) for kind, ch, name, url in results if url}
    # Remove dead legacy official streams only when their existing URL also
    # fails a media-segment check; preserve user-curated and international items.
    kept_entries = []
    legacy_to_check = []
    for index, (meta, old_url) in enumerate(entries):
        group_match = re.search(r'group-title=["\']([^"\']*)', meta, re.I)
        group = group_match.group(1) if group_match else ""
        title_key = norm(meta.split(",", 1)[-1])
        if "شبکه‌های" in group and "رادیو" in group and title_key not in verified_keys:
            kind_unavailable = "ostani" if "استانی" in group else "radio"
            if kind_unavailable in directory_unavailable:
                print(f"PRESERVE LEGACY RADIO (directory unavailable): {meta.split(',',1)[-1]} :: {old_url}", flush=True)
                continue
            legacy_to_check.append((index, old_url))
    # Check legacy URLs concurrently. Serial network timeouts here could keep
    # the workflow busy for many minutes after discovery had already finished.
    legacy_results = {}
    if legacy_to_check:
        with ThreadPoolExecutor(max_workers=12) as legacy_pool:
            checks = list(legacy_pool.map(lambda item: quick_validate(item[1]), legacy_to_check))
        legacy_results = {index: ok for (index, _), ok in zip(legacy_to_check, checks)}
    for index, (meta, old_url) in enumerate(entries):
        if index in legacy_results and legacy_results[index] is False:
            print(f"REMOVED DEFINITIVELY UNAVAILABLE LEGACY RADIO {meta.split(',',1)[-1]} :: {old_url}", flush=True)
            continue
        if index in legacy_results and legacy_results[index] is None:
            print(f"PRESERVED LEGACY RADIO (inconclusive network probe): {meta.split(',',1)[-1]} :: {old_url}", flush=True)
        kept_entries.append([meta, old_url])
    entries = kept_entries

    for kind, ch, name, url in results:
        if not url:
            failed += 1
            print(f"UNVERIFIED {kind} {name} (channel {ch})")
            continue
        group = "ایران / شبکه‌های استانی رادیو" if kind == "ostani" else "ایران / شبکه‌های سراسری رادیو"
        target = station_identity(name)
        match = None
        for entry in entries:
            meta = entry[0]
            gm = re.search(r'group-title="([^"]*)"', meta)
            if not gm or "شبکه‌های" not in gm.group(1):
                continue
            existing = station_identity(meta.split(",", 1)[-1])
            if target and target == existing:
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

    # Deduplicate exact stream URLs and duplicate station names.
    final_entries = []
    seen_urls, seen_names = set(), set()
    for meta, url in entries:
        key_url = url.strip().lower()
        key_name = norm(meta.split(",", 1)[-1])
        if key_url in seen_urls or (key_name and key_name in seen_names):
            continue
        seen_urls.add(key_url)
        seen_names.add(key_name)
        final_entries.append((meta, url))

    lines = ["#EXTM3U", "# Persian radio: official IranSeda streams are included only after HLS media-segment validation."]
    for meta, url in final_entries:
        lines.extend((meta, url))
    PLAYLIST.write_text("\n".join(lines) + "\n", encoding="utf-8")
    report = Path("iranseda-radio-build-report.txt")
    report.write_text(
        f"checked_at_utc={time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}\n"
        f"listed_channels={len(unique)}\nverified_or_updated={len(results)-failed}\n"
        f"provincial_listed={sum(1 for kind,_,_ in unique.values() if kind == 'ostani')}\n"
        f"provincial_verified={sum(1 for kind,_,_,url in results if kind == 'ostani' and url)}\n"
        f"added={added}\nreplaced={replaced}\nunverified={failed}\n"
        f"final_playlist_entries={len(final_entries)}\n"
        f"verified_stations=" + ";".join(f"{kind}|{ch}|{name}|{url}" for kind,ch,name,url in results if url) + "\n"
        f"unverified_stations=" + ";".join(f"{kind}|{ch}|{name}" for kind,ch,name,url in results if not url) + "\n",
        encoding="utf-8",
    )
    print(f"IRANSEDA RADIO: {len(results)-failed}/{len(results)} verified; {added} added, {replaced} updated, {failed} unavailable/unverified.")
    missing_core = [ch for kind, ch, name, url in results
                    if kind == "ostani" and ch in CORE_PROVINCIAL_IDS and not url]
    if missing_core:
        raise SystemExit("Required provincial radio streams are not verified; refusing to package an incomplete radio section. Missing official channel IDs: " + ", ".join(missing_core))

if __name__ == "__main__":
    main()