#!/usr/bin/env python3
"""Build test APK only; never changes, installs, or launches the release APK."""
import os, pathlib, shutil, subprocess, zipfile

HERE = pathlib.Path(__file__).resolve().parent
APP = HERE.parent
TOOLS = pathlib.Path(os.environ.get('TV_SDK_ROOT', str(APP.parent / '.tooling')))
BT = TOOLS / 'build-tools/android-11'
ANDROID = TOOLS / 'platform-19/android-4.4.2/android.jar'
JAVA = pathlib.Path(os.environ.get('JAVA_HOME', '/Library/Java/JavaVirtualMachines/amazon-corretto-11.jdk/Contents/Home')) / 'bin'
OUT = HERE / 'build'
SIGN = APP / '.signing'

def run(args): subprocess.run([str(a) for a in args], check=True, cwd=HERE)

if not (SIGN/'release.jks').is_file(): raise RuntimeError('Build the release first; test APK must use the same certificate')
if OUT.exists(): shutil.rmtree(OUT)
for p in (OUT, OUT/'classes', OUT/'dex'): p.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(JAVA.parent/'jmods/java.base.jmod') as src, zipfile.ZipFile(OUT/'lambda-stubs.jar','w') as dst:
    for name in src.namelist():
        if name.startswith('classes/java/lang/invoke/') and name.endswith('.class'): dst.writestr(name[len('classes/'):],src.read(name))
sources = sorted((HERE/'src').rglob('*.java'))
run([JAVA/'javac','-source','8','-target','8','-encoding','UTF-8','-bootclasspath',ANDROID,'-classpath',OUT/'lambda-stubs.jar','-d',OUT/'classes']+sources)
with zipfile.ZipFile(OUT/'classes.jar','w',zipfile.ZIP_DEFLATED) as z:
    for p in sorted((OUT/'classes').rglob('*.class')): z.write(p,p.relative_to(OUT/'classes'))
run([JAVA/'java','-cp',BT/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','19','--lib',ANDROID,
     '--output',OUT/'dex',OUT/'classes.jar'])
run([BT/'aapt','package','-f','-M',HERE/'AndroidManifest.xml','-I',ANDROID,'-F',OUT/'unsigned.apk'])
with zipfile.ZipFile(OUT/'unsigned.apk','a',zipfile.ZIP_DEFLATED) as z: z.write(OUT/'dex/classes.dex','classes.dex')
run([BT/'zipalign','-f','4',OUT/'unsigned.apk',OUT/'aligned.apk'])
apk = OUT/'Public-TV-tests.apk'
signer = [JAVA/'java','-jar',BT/'lib/apksigner.jar']
run(signer+['sign','--ks',SIGN/'release.jks','--ks-key-alias','public-tv','--ks-pass','file:'+str(SIGN/'password'),
            '--min-sdk-version','19','--v1-signing-enabled','true','--v2-signing-enabled','true',
            '--v4-signing-enabled','false','--out',apk,OUT/'aligned.apk'])
run(signer+['verify','--verbose','--min-sdk-version','19','--max-sdk-version','19',apk])
print(apk)
