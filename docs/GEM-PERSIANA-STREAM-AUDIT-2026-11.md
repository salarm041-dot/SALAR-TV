# GEM / Persiana Sports stream audit — 2026-11-29

## Purpose
Record verified broadcast-lineup changes and separate satellite reception data from internet HLS endpoints. This audit does **not** certify any third-party IPTV URL as playable or authorized.

## GEM: confirmed HD transition
- GEM announced that its 28 channels would stop SD transmission and move to HD-only from 2026-11-05.
- The post-transition lineup lists two Yahsat 52.5°E transponders:
  - 11881 V, 27500, DVB-S2 8PSK
  - 12034 V, 27500, DVB-S2 8PSK
- The five channels GEM TV, GEM Drama, GEM Series, RIVER and RUBIX are listed on 12034 as the canonical channels; the corresponding Plus variants are no longer separate channels in the published lineup.
- Published lineup references: 24Sat report (2026-11-05, updated 2026-11-07), and satellite lineup posts dated 2026-11-05/06:
  - https://24sat.com/flash/gem-group-switches-all-28-channels-to-hd/
  - https://tgchannels.org/channel/satlastnews?first=76849&lang=all&size=30&start=76744
  - https://ru.tgchannels.org/channel/yahsatt?first=-60&lang=all&size=30&start=27775

## Persiana Sports: official satellite data
The official Persiana Sports Telegram channel currently lists:
- Persiana Sports 1 HD, 2 HD, 3 HD, 4 HD and Persiana Fight HD
- 11382 H, 27500, FEC 2/3
- 11343 H, 27500, FEC 5/6
- Older frequencies are also listed in the official channel history; these are satellite RF parameters, not internet stream URLs.
- Official public sources:
  - https://t.me/s/Sportspersiana?before=50375
  - https://t.me/s/Sportspersiana?after=48165

## Current SALAR TV source findings
In `patch/channels.m3u` on `fix/radio-playback-natural-ui`:
- Four Persiana Sports entries still point to:
  - Sports 1: `https://spstr.abntv.live/hls/psstream.m3u8`
  - Sports 2: `https://pepsi.abntv.live/hls/4spstream.m3u8`
  - Sports 3: `https://pepsi3.abntv.live/hls/psp3.m3u8`
  - Sports 4: `https://pepsi4.abntv.live/hls/psp4.m3u8`
- The latest prior automated audit did not receive verified media segments from these four entries. They must remain classified as unverified until re-tested.
- GEM entries still use legacy `@SD` identifiers and multiple third-party Cloudflare Worker / onetv.app proxy URLs. These are not verified official GEM internet endpoints.
- The four Plus entries for Drama, River, Rubix and Series duplicate the canonical channel identities under the new published lineup. Their old stream URLs are not to be silently relabelled as HD.

## Required implementation / acceptance criteria
1. Do not change any active HLS URL solely because a satellite frequency changed.
2. Keep old GEM URLs marked as legacy/unverified until each URL is independently tested.
3. Build a canonical GEM HD metadata map from the published 28-channel lineup; map merged Plus aliases to the canonical channel, but do not delete legacy records until the app's channel-ID and favorites migration behavior is tested.
4. For every candidate internet endpoint, test: HTTP response, valid HLS master/media playlist, at least one media segment download, and actual Android Media3 playback.
5. For Persiana Sports, inspect the official website/player and official Telegram live feed for permitted public playback endpoints. Do not bypass login, DRM, geo-restrictions, or access controls.
6. No candidate becomes the default channel URL without successful media-segment and Android playback tests.
7. No automatic main-list replacement: audit results are reported for approval first.

## Important distinction
Satellite transponder changes (frequency, polarization, symbol rate, DVB-S2 modulation) do not reveal or directly determine the broadcaster's internet HLS URL. A receiver can tune the new HD service while an old third-party IPTV proxy continues to fail, or vice versa.


## Additional GEM internet-stream lead — 2026-11-29
- The current official GEM website lists its channel catalogue and says the networks are available on Yahsat; the pages inspected do not publish direct HLS playlist URLs:
  - https://www.gemgroup.tv/
  - https://www.gemgroup.tv/en/channels
- A public third-party IPTV repository publishes CloudFront HLS candidates under `d2e40kvaojifd6.cloudfront.net`, including:
  - GEM TV: `https://d2e40kvaojifd6.cloudfront.net/stream/gem_tv/playlist.m3u8`
  - GEM Drama: `https://d2e40kvaojifd6.cloudfront.net/stream/gem_drama/playlist.m3u8`
  - GEM 24B: `https://d2e40kvaojifd6.cloudfront.net/stream/24b/playlist.m3u8`
- These are third-party directory entries, not broadcaster-confirmed sources. Attempts to open the manifests from the available inspection environment were inaccessible. Therefore no HTTP/HLS/media-segment or Android playback success is claimed, and none of these candidates has been inserted into the app.
- Source listing: https://github.com/iptv-restream/mxtv/blob/main/countries/GEM%20ONLINE.txt
- A separate public directory currently reports zero playable sources for GEM Sport in its browser check; this is a failed check from that directory's environment, not proof that the channel is universally offline:
  - https://publiciptv.com/channels/gemsporttr

## Next test gate
Before adopting any CloudFront candidate, test it from a normal network and from the target Android device (without VPN), fetch the master/media playlist and at least one segment, then confirm sustained Media3 playback. Keep it as an unverified candidate until all gates pass.
