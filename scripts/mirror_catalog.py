#!/usr/bin/env python3
"""Mirror only the public GitHub catalog; never copy private application sources."""
import base64
import hashlib
import json
from pathlib import Path
import subprocess
import sys

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/"tools"))
import tv_service
from catalog import validate

URL="https://tv-history.bowenv.com/tv-apps/v1/apps/public-tv/channels.json"


def mirror():
    source=ROOT/"live-tv/channels.json"
    data=source.read_bytes();value=json.loads(data)
    validate(value)
    remote=json.loads(subprocess.check_output([
        "gh","api","repos/BenEcon/tv-channels/contents/channels.json?ref=main"],timeout=90))
    if base64.b64decode(remote["content"])!=data:
        raise ValueError("Publish the public GitHub catalog before mirroring")
    digest=hashlib.sha256(data).hexdigest()
    stage="/home/opc/tv-channels-upload"
    tv_service.transfer({"channels.json":data,"activate_catalog.py":Path(__file__).with_name("activate_catalog.py")},stage)
    tv_service.ssh("sudo","-n","python3",stage+"/activate_catalog.py",stage+"/channels.json",digest)
    downloaded=subprocess.check_output([
        "curl","--fail","--silent","--show-error","--tlsv1.2","--tls-max","1.2",
        "--connect-timeout","15","--max-time","60",URL],timeout=65)
    if downloaded!=data: raise ValueError("Public HTTPS catalog differs from GitHub")
    print(json.dumps({"httpsVerified":True,"revision":value["revision"],"sha256":digest,"size":len(data)}))


if __name__=="__main__": mirror()
