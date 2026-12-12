#!/usr/bin/env python3
"""Install a verified public catalog at one exact HTTPS path. Run on the server."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

CONFIG = Path("/www/server/panel/vhost/nginx/tv-history.bowenv.com.conf")
DESTINATION = Path("/var/lib/tv-channels/channels.json")
NGINX = "/www/server/nginx/sbin/nginx"
MARKER = "    # TV-PUBLIC-CHANNELS-BEGIN\n"
END = "    # TV-PUBLIC-CHANNELS-END\n"
BLOCK = """    # TV-PUBLIC-CHANNELS-BEGIN
    location = /tv-apps/v1/apps/public-tv/channels.json {
        alias /var/lib/tv-channels/channels.json;
        default_type application/json;
        add_header Cache-Control "no-cache";
        add_header X-Content-Type-Options nosniff;
        access_log off;
        limit_except GET { deny all; }
    }
    # TV-PUBLIC-CHANNELS-END
"""


def check_version(old, new):
    if type(new.get("revision")) is not int or new["revision"] < 1 or not new.get("channels"):
        raise ValueError("Invalid catalog")
    if old is not None:
        if old["revision"] > new["revision"]:
            raise ValueError("Cannot roll back catalog revision")
        if old["revision"] == new["revision"] and old != new:
            raise ValueError("A catalog revision is immutable")


def atomic(path, data, mode=0o644):
    fd, name = tempfile.mkstemp(dir=str(path.parent))
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data);stream.flush();os.fsync(stream.fileno())
        os.chmod(name, mode)
        os.replace(name, str(path))
    finally:
        if os.path.exists(name): os.unlink(name)


def activate(source, expected):
    data=Path(source).read_bytes()
    if len(data)>2*1024*1024 or hashlib.sha256(data).hexdigest()!=expected:
        raise ValueError("Catalog digest mismatch")
    new=json.loads(data.decode("utf-8"))
    old_data=DESTINATION.read_bytes() if DESTINATION.exists() else None
    check_version(json.loads(old_data.decode("utf-8")) if old_data else None,new)
    original=CONFIG.read_text()
    if MARKER in original:
        start=original.index(MARKER);end=original.index(END,start)+len(END)
        revised=original[:start]+BLOCK+original[end:]
    else:
        anchor="    # TV-APPS-MAINTENANCE-BEGIN\n"
        if original.count(anchor)!=1:
            raise ValueError("Expected dedicated maintenance HTTPS host")
        revised=original.replace(anchor,BLOCK+anchor,1)
    DESTINATION.parent.mkdir(mode=0o755,parents=True,exist_ok=True)
    atomic(DESTINATION,data)
    changed=revised!=original
    try:
        if changed:
            backup=CONFIG.with_suffix(".conf.before-tv-channels")
            if not backup.exists(): atomic(backup,original.encode("utf-8"),0o600)
            atomic(CONFIG,revised.encode("utf-8"),CONFIG.stat().st_mode & 0o777)
        subprocess.check_call([NGINX,"-t"])
        if changed: subprocess.check_call([NGINX,"-s","reload"])
    except Exception:
        if changed:
            atomic(CONFIG,original.encode("utf-8"),CONFIG.stat().st_mode & 0o777)
        if old_data is not None: atomic(DESTINATION,old_data)
        else: DESTINATION.unlink()
        raise
    return {"activated":True,"revision":new["revision"],"sha256":expected,"size":len(data)}


if __name__=="__main__":
    import sys
    print(json.dumps(activate(sys.argv[1],sys.argv[2])))
