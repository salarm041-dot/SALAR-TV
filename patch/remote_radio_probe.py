#!/usr/bin/env python3
"""Bounded independent HTTP reachability diagnostics for IranSeda radio URLs.

HTTP reachability only: this service does not return HLS bodies or media bytes,
so results are never treated as proof of stream playback.
"""
import json
import re
import time
from pathlib import Path
from urllib.parse import urlparse
from urllib.error import HTTPError
from urllib.request import Request, urlopen

API = "https://api.check-host.cc"
REGIONS = ["DE", "NL", "US"]
HEADERS = {
    "Accept": "application/json",
    "Content-Type": "application/json",
    "User-Agent": "SALAR-TV-radio-diagnostic/1.1",
}
PLAYLIST = Path("patch/radio-candidates.m3u")
REPORT = Path("remote-radio-reachability.json")
CDN_HOSTS = ("s0cdn1", "s1cdn3", "s2cdn3")
MAX_TARGETS = 12
REQUEST_TIMEOUT = 10

def write_report(results, total, phase):
    counts = {}
    for item in results:
        status = item.get("status", "queued")
        counts[status] = counts.get(status, 0) + 1
    report = {
        "checked_at_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "service": "Check-Host.cc distributed HTTP probe",
        "regions": REGIONS,
        "targets": total,
        "completed_results": len(results),
        "phase": phase,
        "status_counts": counts,
        "important_limit": (
            "HTTP reachability only. The remote service does not return the HLS body "
            "or media-segment bytes; this is not stream verification or proof of audio playback."
        ),
        "results": results,
    }
    REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

def request_json(url, payload=None):
    data = None if payload is None else json.dumps(payload).encode("utf-8")
    req = Request(url, data=data, headers=HEADERS, method="GET" if data is None else "POST")
    with urlopen(req, timeout=REQUEST_TIMEOUT) as response:
        return json.loads(response.read().decode("utf-8", "replace"))

def collect_targets():
    playlist_targets = []
    if PLAYLIST.exists():
        meta = None
        for raw in PLAYLIST.read_text(encoding="utf-8-sig").splitlines():
            line = raw.strip()
            if line.startswith("#EXTINF"):
                meta = line
            elif line.startswith(("http://", "https://")) and meta:
                group_name = ""
                marker = "group-title="
                position = meta.lower().find(marker)
                if position >= 0:
                    tail = meta[position + len(marker):].lstrip()
                    if tail and tail[0] in ("\\\"","'"):
                        quote = tail[0]
                        group_name = tail[1:].split(quote, 1)[0]
                title = meta.split(",", 1)[-1].strip()
                host = (urlparse(line).hostname or "").lower()
                if ("شبکه‌های" in group_name and "رادیو" in group_name
                        and ("iranseda.ir" in host or "irib.ir" in host)
                        and ".m3u8" in line.lower()):
                    playlist_targets.append({"station": title, "url": line, "source": "current-radio-playlist"})
                meta = None

    # Reserve two slots so these provincial stations are never crowded out
    # by the main playlist in the bounded diagnostic batch.
    priority_targets = [
        {"station": "رادیو مریوان",
         "url": "https://s0cdn1.iranseda.ir/liveedgeprovincial/radio-marivan/playlist.m3u8",
         "source": "additional-official-cdn-candidate"},
        {"station": "رادیو مراغه",
         "url": "https://s0cdn1.iranseda.ir/liveedgeprovincial/radio-maragheh/playlist.m3u8",
         "source": "additional-official-cdn-candidate"},
    ]

    unique_playlist = {}
    for item in playlist_targets:
        unique_playlist.setdefault(item["url"], item)
    unique_priority = {}
    for item in priority_targets:
        unique_priority.setdefault(item["url"], item)

    selected = list(unique_playlist.values())[:MAX_TARGETS - len(unique_priority)]
    selected_urls = {item["url"] for item in selected}
    selected.extend(item for item in unique_priority.values() if item["url"] not in selected_urls)
    return selected[:MAX_TARGETS]

def dispatch(item):
    payload = {"target": item["url"], "region": REGIONS, "timeout": 10000}
    try:
        result = request_json(API + "/http", payload)
        if not result.get("success") or not result.get("uuid"):
            raise RuntimeError("API did not return a successful check UUID: " + str(result)[:200])
        return {
            **item,
            "uuid": result["uuid"],
            "api_url": result.get("apiURL") or (API + "/report/" + result["uuid"]),
            "report_url": result.get("reportURL"),
            "status": "queued",
            "dispatch_error": None,
        }
    except Exception as exc:
        code = getattr(exc, "code", None)
        status = "probe-service-unavailable" if code in (429, 500, 502, 503, 504) else "probe-unavailable"
        return {**item, "uuid": None, "api_url": None, "report_url": None,
                "status": status,
                "dispatch_error": type(exc).__name__ + ": " + str(exc)[:180],
                "nodes": {}}

def read_result(job):
    if not job.get("api_url"):
        # Preserve provider outages and deliberately skipped jobs; do not
        # relabel them as station-level failures during result collection.
        status = job.get("status") or "probe-unavailable"
        return {**job, "status": status, "nodes": job.get("nodes") or {}}
    try:
        payload = request_json(job["api_url"])
        data = payload.get("data") or {}
        nodes = {}
        codes = []
        for node, info in data.items():
            checks = info.get("checks") or []
            node_checks = []
            for check in checks:
                code = check.get("http_status")
                if code is not None:
                    codes.append(int(code))
                node_checks.append({
                    "http_status": code,
                    "message": check.get("http_statustext") or check.get("errortext") or "",
                    "status": check.get("status"),
                    "connection_time": check.get("connectiontime"),
                    "target_ip": check.get("target_ip"),
                })
            nodes[node] = node_checks
        if any(code in (200, 206) for code in codes):
            status = "remote-http-reachable"
        elif codes and all(code in (404, 410) for code in codes):
            status = "remote-http-not-found"
        elif codes:
            status = "remote-http-error"
        else:
            status = "inconclusive-no-node-result"
        return {**job, "status": status, "nodes": nodes,
                "reported_target": payload.get("target"),
                "report_created_at": payload.get("created_at")}
    except Exception as exc:
        return {**job, "status": "result-fetch-error",
                "result_error": type(exc).__name__ + ": " + str(exc)[:180], "nodes": {}}

def main():
    targets = collect_targets()
    print("REMOTE RADIO DIAGNOSTIC START:", len(targets), "unique URLs (bounded batch)", flush=True)
    results = []
    jobs = []
    for index, item in enumerate(targets, 1):
        job = dispatch(item)
        jobs.append(job)
        results.append(job)
        write_report(results, len(targets), "dispatch")
        print(f"REMOTE DISPATCH {index}/{len(targets)} {item['station']}: "
              f"{'queued' if job.get('uuid') else job['status']}", flush=True)
        if job["status"] == "probe-service-unavailable":
            # A provider-side 5xx/429 is a service outage, not a station result.
            # Stop dispatching instead of repeating requests that cannot run.
            for remaining in targets[index:]:
                skipped = {
                    **remaining, "uuid": None, "api_url": None, "report_url": None,
                    "status": "probe-service-unavailable",
                    "dispatch_error": "Skipped after the probe provider returned a service error.",
                    "nodes": {},
                }
                jobs.append(skipped)
                results.append(skipped)
            write_report(results, len(targets), "provider-unavailable")
            break
        if index < len(targets):
            time.sleep(2.2)

    time.sleep(12)
    for index, job in enumerate(jobs, 1):
        result = read_result(job)
        results[index - 1] = result
        write_report(results, len(targets), "collect-results")
        print(f"REMOTE RESULT {index}/{len(jobs)} {job['station']}: {result['status']}", flush=True)
        if index < len(jobs):
            time.sleep(2.2)

    write_report(results, len(targets), "complete")
    counts = {}
    for result in results:
        counts[result["status"]] = counts.get(result["status"], 0) + 1
    print("REMOTE RADIO DIAGNOSTIC COMPLETE:", json.dumps(counts, ensure_ascii=False), flush=True)

if __name__ == "__main__":
    main()
