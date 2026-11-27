#!/usr/bin/env python3
"""Continuous H.264 Baseline HLS; --with-audio adds AAC for an audio-capable VM."""
import argparse
import functools
import http.server
import pathlib
import signal
import subprocess
import tempfile
import time


class Handler(http.server.SimpleHTTPRequestHandler):
    def log_message(self,*args): pass


def stop(*args): raise KeyboardInterrupt()


signal.signal(signal.SIGTERM,stop)
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument("--with-audio",action="store_true")
args=parser.parse_args()
with tempfile.TemporaryDirectory(prefix="publictv-hls-") as folder:
    command=["ffmpeg","-hide_banner","-loglevel","error","-re","-f","lavfi","-i","testsrc2=size=320x180:rate=12"]
    if args.with_audio: command+=["-re","-f","lavfi","-i","sine=frequency=440:sample_rate=44100"]
    command += [
        "-c:v","libx264","-preset","ultrafast","-profile:v","baseline","-pix_fmt","yuv420p",
        "-b:v","300k","-g","24","-keyint_min","24","-sc_threshold","0",
        "-c:a","aac","-b:a","64k","-f","hls","-hls_time","2","-hls_list_size","16",
        "-hls_delete_threshold","16","-hls_flags","delete_segments+independent_segments+program_date_time",
        str(pathlib.Path(folder)/"live.m3u8")]
    ffmpeg=subprocess.Popen(command)
    server=http.server.ThreadingHTTPServer(("127.0.0.1",18769),functools.partial(Handler,directory=folder))
    try:
        time.sleep(5)
        if ffmpeg.poll() is not None: raise RuntimeError("ffmpeg stopped")
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close();ffmpeg.terminate();ffmpeg.wait(timeout=10)
