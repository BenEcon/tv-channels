#!/usr/bin/env python3
"""Validate a catalog, bump its revision, or export an M3U playlist."""
import argparse
import datetime
import json
import pathlib
import re
import urllib.parse

ROOT = pathlib.Path(__file__).resolve().parents[1]


def url(value):
    assert isinstance(value, str) and len(value) <= 2048, "URL must be text <= 2048 characters"
    parsed = urllib.parse.urlsplit(value)
    assert parsed.scheme in ("http", "https") and parsed.hostname and not parsed.username and not parsed.password and not parsed.fragment, "Invalid HTTP(S) URL"
    assert not any(c in value for c in "\r\n\t "), "Whitespace in URL"


def text(obj, key, maximum):
    value = obj[key]
    assert isinstance(value,str) and value.strip() and len(value) <= maximum, f"Invalid {key}"


def validate(data):
    assert data["schema_version"] == 1, "Unknown schema"
    assert type(data["revision"]) is int and 0 < data["revision"] <= 9007199254740991, "Invalid revision"
    assert type(data["min_app_version"]) is int and 0 < data["min_app_version"] <= 1, "Unsupported app version"
    assert datetime.datetime.fromisoformat(data["updated_at"].replace("Z","+00:00")).tzinfo is not None, "Timestamp needs timezone"
    assert isinstance(data["channels"],list) and 0 < len(data["channels"]) <= 1000, "Empty or oversized catalog"
    ids, numbers = set(), set()
    for channel in data["channels"]:
        text(channel,"id",64); text(channel,"name",80); text(channel,"group",32); text(channel,"region",48)
        assert re.fullmatch(r"[a-z0-9][a-z0-9-]*",channel["id"]), "Invalid channel ID"
        assert channel["id"] not in ids, "Duplicate ID"
        ids.add(channel["id"])
        assert type(channel["number"]) is int and 0 < channel["number"] <= 9999, "Invalid channel number"
        assert channel["number"] not in numbers, "Duplicate channel number"
        numbers.add(channel["number"]); url(channel["source"])
        assert len(channel.get("note","")) <= 400, "Note too long"
        assert isinstance(channel.get("aliases", ""), str) and len(channel.get("aliases", "")) <= 160, "Invalid aliases"
        assert isinstance(channel["streams"],list) and 0 < len(channel["streams"]) <= 8, "Invalid stream count"
        seen = set()
        for stream in channel["streams"]:
            text(stream,"name",80); url(stream["url"])
            if "required_audio_mime" in stream:
                assert stream["required_audio_mime"] == "audio/ac3", "Unsupported audio requirement"
            assert stream["url"] not in seen, "Duplicate stream"
            seen.add(stream["url"])
            for key,value in stream.get("headers",{}).items():
                assert key in ("User-Agent","Referer","Origin"), "Unsupported header"
                assert isinstance(value,str) and len(value)<=1024 and "\r" not in value and "\n" not in value, "Unsafe header"
    web_channels = data.get("web_channels", [])
    assert isinstance(web_channels, list) and len(web_channels) <= 100, "Invalid official entry count"
    for channel in web_channels:
        text(channel, "id", 64); text(channel, "name", 80)
        assert re.fullmatch(r"web-[a-z0-9-]+", channel["id"]), "Invalid official entry ID"
        assert channel["id"] not in ids, "Duplicate ID"
        ids.add(channel["id"])
        url(channel["url"])
        parsed = urllib.parse.urlsplit(channel["url"])
        assert parsed.scheme == "https" and parsed.hostname == "tv.cctv.com" and parsed.port is None, "Unofficial website"
        assert not parsed.query and re.fullmatch(r"/live/[a-z0-9]+/", parsed.path), "Invalid official live page"
        assert isinstance(channel.get("aliases", ""), str) and len(channel.get("aliases", "")) <= 160, "Invalid aliases"
    return data


def export(data):
    lines = ["#EXTM3U"]
    for channel in data["channels"]:
        for stream in channel["streams"]:
            clean = lambda s: s.replace('"', "'").replace("\n"," ").replace("\r"," ")
            lines.append(f'#EXTINF:-1 tvg-id="{channel["id"]}" group-title="{clean(channel["group"])}",{clean(channel["name"])}')
            for key,option in (("User-Agent","http-user-agent"),("Referer","http-referrer")):
                if key in stream.get("headers",{}): lines.append("#EXTVLCOPT:"+option+"="+stream["headers"][key])
            lines.append(stream["url"])
    return "\n".join(lines)+"\n"


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command",choices=["validate","bump","export"],nargs="?",default="validate")
    parser.add_argument("--file",type=pathlib.Path,default=ROOT/"channels.json")
    args=parser.parse_args()
    data=validate(json.loads(args.file.read_text()))
    if args.command=="bump":
        data["revision"]+=1
        data["updated_at"]=datetime.datetime.now(datetime.timezone.utc).isoformat()
        args.file.write_text(json.dumps(data,ensure_ascii=False,indent=2)+"\n")
    if args.command in ("bump","export"):
        (args.file.parent/"channels.m3u").write_text(export(data))
    print(f'Valid: revision {data["revision"]}, {len(data["channels"])} channels')


if __name__=="__main__": main()
