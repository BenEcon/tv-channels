#!/usr/bin/env python3
"""Prepare the pinned Google SDK pieces locally (macOS, JDK 11 required)."""
import hashlib, os, pathlib, urllib.request, zipfile

ROOT = pathlib.Path(os.environ.get('TV_SDK_ROOT', str(pathlib.Path(__file__).resolve().parents[3] / '.tooling')))
PACKAGES = [
    ('build-tools', 'f6d24b187cc6bd534c6c37604205171784ac5621.build-tools_r30.0.3-macosx.zip', '0807cd3f0dbc33c8be7f3d6faa263f6b14b502b7'),
    ('platform-19', 'android-19_r04.zip', '2ff20d89e68f2f5390981342e009db5a2d456aaa'),
    ('platform-33', 'platform-33-ext5_r01.zip', 'a6499e158fdd7140e3e466314b273016281fefcc'),
    ('platform-tools', 'platform-tools_r37.0.3-darwin.zip', 'd48920e2650321710b4d15d3acd9e277d59cd55b'),
]
(ROOT/'downloads').mkdir(parents=True, exist_ok=True)
for name, remote, checksum in PACKAGES:
    archive = ROOT/'downloads'/(name+'.zip')
    if not archive.exists():
        print('Downloading',name,flush=True)
        urllib.request.urlretrieve('https://dl.google.com/android/repository/'+remote, archive)
    if hashlib.sha1(archive.read_bytes()).hexdigest() != checksum:
        raise RuntimeError('SDK checksum mismatch: '+name)
    if not (ROOT/name).exists():
        with zipfile.ZipFile(archive) as z: z.extractall(ROOT/name)
    print('Verified',name,flush=True)
for rel in ('build-tools/android-11/aapt', 'build-tools/android-11/aapt2',
            'build-tools/android-11/zipalign', 'build-tools/android-11/dexdump',
            'platform-tools/platform-tools/adb'):
    (ROOT/rel).chmod(0o755)
print('SDK ready. Google SDK tools are subject to https://developer.android.com/studio/terms')
