#!/usr/bin/env python3
"""Local, moving HLS fixture. Run with --media pointing to generated api19-low.*."""
import argparse
import http.server
import pathlib
import time

parser = argparse.ArgumentParser()
parser.add_argument("--media", type=pathlib.Path, required=True)
args = parser.parse_args()
segments = sorted(args.media.glob("low-*.ts"))
assert len(segments) >= 4, "Need at least four H.264/AAC MPEG-TS fixtures"
started = time.monotonic()


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/live.m3u8":
            seq = int((time.monotonic() - started) / 4)
            data = ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n"
                    + f"#EXT-X-MEDIA-SEQUENCE:{seq}\n"
                    + "".join(f"#EXT-X-DISCONTINUITY\n#EXTINF:4.0,\n/segment-{i}.ts\n" for i in range(seq,seq+4))).encode()
            mime = "application/vnd.apple.mpegurl"
        elif self.path.startswith("/segment-") and self.path.endswith(".ts"):
            try: data = segments[int(self.path[9:-3]) % len(segments)].read_bytes()
            except (ValueError, IndexError): self.send_error(404); return
            mime = "video/mp2t"
        else:
            self.send_error(404); return
        self.send_response(200); self.send_header("Content-Type",mime)
        self.send_header("Content-Length",str(len(data))); self.end_headers(); self.wfile.write(data)
    def log_message(self,*args): pass


http.server.ThreadingHTTPServer(("127.0.0.1",18769),Handler).serve_forever()
