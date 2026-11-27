#!/usr/bin/env python3
"""Bounded HLS checks: follow variants, then fetch an actual media fragment."""
import argparse
import concurrent.futures
import datetime
import json
import pathlib
import urllib.parse
import urllib.request

AGENT = "Mozilla/5.0 (compatible; PublicTV/1.0)"


def fetch(url, headers=None, limit=262144):
    request = urllib.request.Request(url, headers={"User-Agent": AGENT, **(headers or {})})
    with urllib.request.urlopen(request, timeout=12) as response:
        return response.read(limit), response.url


def probe(stream):
    try:
        url = stream["url"]
        headers = stream.get("headers", {})
        for _ in range(5):
            data, base = fetch(url, headers)
            text = data.decode("utf-8-sig")
            if not text.lstrip().startswith("#EXTM3U"):
                raise ValueError("Response is not an HLS playlist")
            lines = [line.strip() for line in text.splitlines() if line.strip()]
            if any(line.startswith("#EXT-X-STREAM-INF:") for line in lines):
                # First advertised rendition; the player handles adaptive selection.
                index = next(i for i, line in enumerate(lines) if line.startswith("#EXT-X-STREAM-INF:"))
                url = urllib.parse.urljoin(base, lines[index + 1])
                continue
            if any(line.startswith("#EXT-X-KEY:") and "METHOD=NONE" not in line for line in lines):
                raise ValueError("Encrypted HLS requires separate playback verification")
            fragments = [line for line in lines if not line.startswith("#")]
            if not fragments:
                raise ValueError("No media fragments")
            fragment, _ = fetch(urllib.parse.urljoin(base, fragments[-1]), headers, 32768)
            # MPEG-TS sync byte, ADTS AAC, or ISO BMFF box signature.
            ts = any(fragment[i:i + 1] == b"\x47" and fragment[i + 188:i + 189] == b"\x47"
                     for i in range(min(188, max(0, len(fragment) - 188))))
            bmff = fragment[4:8] in (b"styp", b"ftyp", b"moof", b"sidx")
            aac = len(fragment) > 2 and fragment[0] == 255 and fragment[1] & 0xF6 == 0xF0
            if not (ts or bmff or aac):
                raise ValueError("Fragment is not recognizable media")
            return {"ok": True, "bytes": len(fragment), "playlist": base}
        raise ValueError("Playlist recursion limit")
    except Exception as error:
        return {"ok": False, "error": str(error)[:180]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("catalog", nargs="?", default="channels.json")
    parser.add_argument("--output", default="health.json")
    args = parser.parse_args()
    catalog = json.loads(pathlib.Path(args.catalog).read_text())
    jobs = [(channel, stream) for channel in catalog["channels"] for stream in channel["streams"]]
    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as executor:
        futures = {executor.submit(probe, stream): (channel, stream) for channel, stream in jobs}
        for future in concurrent.futures.as_completed(futures):
            channel, stream = futures[future]
            results.append({"channel": channel["id"], "name": channel["name"],
                            "url": stream["url"], **future.result()})
    report = {"checked_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
              "revision": catalog["revision"], "results": results}
    pathlib.Path(args.output).write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    print(f'{sum(r["ok"] for r in results)}/{len(results)} streams returned media; report: {args.output}')


if __name__ == "__main__":
    main()
