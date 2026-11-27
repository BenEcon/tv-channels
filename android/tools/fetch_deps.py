#!/usr/bin/env python3
"""Download pinned Android libraries from Google Maven and Maven Central."""
import json, pathlib, urllib.request, zipfile, xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
OUT = ROOT / 'deps'
OUT.mkdir(parents=True, exist_ok=True)
NS = {'m': 'http://maven.apache.org/POM/4.0.0'}
seen = {}
# Versions inherited from Guava's parent POM, pinned for reproducibility.
PIN = {
    ('com.google.code.findbugs', 'jsr305'): '3.0.2',
    ('org.checkerframework', 'checker-qual'): '3.12.0',
    ('com.google.errorprone', 'error_prone_annotations'): '2.11.0',
    ('com.google.j2objc', 'j2objc-annotations'): '1.3',
    ('androidx.annotation', 'annotation'): '1.3.0',
}

def download(url, dest):
    if not dest.exists():
        with urllib.request.urlopen(url, timeout=90) as response:
            dest.write_bytes(response.read())

def fetch(group, artifact, version, kind=None):
    version = PIN.get((group, artifact), version).strip('[]')
    key = (group, artifact)
    if key in seen:
        return
    seen[key] = version
    base = ('https://dl.google.com/dl/android/maven2/' if group.startswith(('androidx.', 'com.google.android.exoplayer'))
            else 'https://repo.maven.apache.org/maven2/')
    stem = artifact + '-' + version
    url = base + group.replace('.', '/') + '/' + artifact + '/' + version + '/' + stem
    folder = OUT / stem
    folder.mkdir(exist_ok=True)
    pom = folder / (stem + '.pom')
    download(url + '.pom', pom)
    tree = ET.parse(pom).getroot()
    def value(node, name, default=''):
        return node.findtext('m:' + name, default, NS)
    packaging = kind or value(tree, 'packaging', 'jar')
    if packaging == 'bundle':
        packaging = 'jar'
    if packaging not in ('jar', 'aar'):
        raise ValueError((group, artifact, version, packaging))
    package = folder / (stem + '.' + packaging)
    download(url + '.' + packaging, package)
    if packaging == 'aar':
        with zipfile.ZipFile(package) as z:
            z.extractall(folder / 'unpacked')
    print(group + ':' + artifact + ':' + version, flush=True)
    for dep in tree.findall('m:dependencies/m:dependency', NS):
        if value(dep, 'scope') in ('test', 'provided') or value(dep, 'optional') == 'true':
            continue
        g, a, v = value(dep, 'groupId'), value(dep, 'artifactId'), value(dep, 'version')
        v = PIN.get((g, a), v)
        if not v or '${' in v:
            raise ValueError('Unresolved dependency: ' + str((g, a, v)))
        fetch(g, a, v, value(dep, 'type') or None)

fetch('org.conscrypt', 'conscrypt-android', '2.5.2', 'aar')
fetch('com.google.android.exoplayer', 'exoplayer-core', '2.19.1')
fetch('com.google.android.exoplayer', 'exoplayer-hls', '2.19.1')
(OUT / 'resolved.json').write_text(json.dumps({':'.join(k): v for k,v in seen.items()}, indent=2) + '\n')
