#!/usr/bin/env python3
"""Build/sign a single-DEX API19 APK without a global Android/Gradle install."""
import argparse, base64, hashlib, json, os, pathlib, re, secrets, shutil, subprocess, urllib.parse, zipfile, xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
SHARED = ROOT.parents[1] / 'maintenance/android'
TOOLS = pathlib.Path(os.environ.get('TV_SDK_ROOT', str(ROOT.parents[1] / '.tooling')))
BT = TOOLS / 'build-tools/android-11'
ANDROID = next((TOOLS / 'platform-33').glob('*/android.jar'))
API19 = TOOLS / 'platform-19/android-4.4.2/android.jar'
JAVA = pathlib.Path(os.environ.get('JAVA_HOME', '/Library/Java/JavaVirtualMachines/amazon-corretto-11.jdk/Contents/Home')) / 'bin'
BUILD = ROOT / 'build'
DIST = ROOT.parent / 'dist'
SIGN = ROOT / '.signing'
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--output',type=pathlib.Path)
args=parser.parse_args()
version=ET.parse(ROOT/'AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')

def run(args):
    subprocess.run([str(a) for a in args], cwd=ROOT, check=True)

if BUILD.exists(): shutil.rmtree(BUILD)
for p in (BUILD, BUILD/'gen', BUILD/'classes', BUILD/'api19-check', BUILD/'dex', DIST): p.mkdir(parents=True, exist_ok=True)
assets=BUILD/'assets';shutil.copytree(ROOT/'assets',assets)
shutil.copytree(SHARED/'assets',assets,dirs_exist_ok=True)
shutil.copyfile(ROOT.parent/'channels.json',assets/'channels.json')
packages, res_zips, jars, rules = [], [], [], []
for folder in sorted((pathlib.Path(os.environ.get('TV_DEPS_ROOT', str(ROOT/'deps')))).iterdir()):
    if not folder.is_dir(): continue
    unpack = folder/'unpacked'
    if unpack.exists():
        manifest = ET.parse(unpack/'AndroidManifest.xml').getroot()
        package = manifest.get('package')
        if package: packages.append(package)
        sdk = manifest.find('uses-sdk')
        if sdk is not None:
            minimum = int(sdk.get('{http://schemas.android.com/apk/res/android}minSdkVersion', '1'))
            if minimum > 19: raise RuntimeError('Dependency requires API >19: '+folder.name)
        jars += list(unpack.glob('classes.jar')) + list(unpack.glob('libs/*.jar'))
        if (unpack/'proguard.txt').exists(): rules.append(unpack/'proguard.txt')
        res = unpack/'res'
        if res.exists() and list(res.rglob('*.xml')):
            output = BUILD/(folder.name+'-res.zip')
            run([BT/'aapt2','compile','--dir',res,'-o',output])
            res_zips.append(output)
    else: jars += list(folder.glob('*.jar'))
app_res = BUILD/'app-res.zip'
run([BT/'aapt2','compile','--dir',ROOT/'res','-o',app_res])
link = [BT/'aapt2','link','-o',BUILD/'resources.apk','-I',ANDROID,'--manifest',ROOT/'AndroidManifest.xml',
        '--java',BUILD/'gen','--auto-add-overlay','--extra-packages',':'.join(packages),'-A',assets]
for res in res_zips+[app_res]: link += ['-R',res]
run(link)
lambda_stub = BUILD/'lambda-compiler-stubs.jar'
# javac needs lambda metadata; R8 desugars it, and these JDK classes are never packaged.
with zipfile.ZipFile(JAVA.parent/'jmods/java.base.jmod') as src, zipfile.ZipFile(lambda_stub,'w') as dst:
    for name in src.namelist():
        if name.startswith('classes/java/lang/invoke/') and name.endswith('.class'):
            dst.writestr(name[len('classes/'):],src.read(name))
classpath = os.pathsep.join(str(p) for p in jars+[lambda_stub])
sources = sorted((ROOT/'src').rglob('*.java')) + sorted((SHARED/'src').rglob('*.java')) + sorted((BUILD/'gen').rglob('*.java'))
# Check the application's own calls against the actual Android 4.4 API stubs.
run([JAVA/'javac','-source','8','-target','8','-encoding','UTF-8','-bootclasspath',API19,
     '-classpath',classpath,'-d',BUILD/'api19-check']+sources)
shutil.copytree(BUILD/'api19-check',BUILD/'classes',dirs_exist_ok=True)
with zipfile.ZipFile(BUILD/'app-classes.jar','w',zipfile.ZIP_DEFLATED) as z:
    for f in sorted((BUILD/'classes').rglob('*.class')): z.write(f,f.relative_to(BUILD/'classes'))
config = BUILD/'r8.pro'
config.write_text('''-keep class app.publictv.tv.** { *; }
-keep class app.tv.maintenance.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontobfuscate
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-dontwarn kotlin.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
''')
cmd = [JAVA/'java','-Xmx2g','-cp',BT/'lib/d8.jar','com.android.tools.r8.R8','--release','--min-api','19',
       '--lib',ANDROID,'--pg-conf',config,'--output',BUILD/'dex']
diagnostics = ROOT/'emulator-tests/r8-diagnostics.pro'
if diagnostics.exists(): cmd += ['--pg-conf',diagnostics]
for rule in rules: cmd += ['--pg-conf',rule]
run(cmd+[BUILD/'app-classes.jar']+jars)
dexes = list((BUILD/'dex').glob('*.dex'))
if len(dexes) != 1 or dexes[0].name != 'classes.dex':
    raise RuntimeError('API19 package must remain single-DEX to avoid legacy multidex bootstrap')
unsigned = BUILD/'unsigned.apk'
shutil.copyfile(BUILD/'resources.apk',unsigned)
with zipfile.ZipFile(unsigned,'a',zipfile.ZIP_DEFLATED) as z:
    z.write(dexes[0],'classes.dex')
    for native in (pathlib.Path(os.environ.get('TV_DEPS_ROOT',str(ROOT/'deps')))/'conscrypt-android-2.5.2/unpacked/jni').rglob('*.so'):
        z.write(native, 'lib/'+str(native.relative_to(pathlib.Path(os.environ.get('TV_DEPS_ROOT',str(ROOT/'deps')))/'conscrypt-android-2.5.2/unpacked/jni')))
aligned = BUILD/'aligned.apk'
run([BT/'zipalign','-f','4',unsigned,aligned])
SIGN.mkdir(mode=0o700,exist_ok=True)
password_file = SIGN/'password'
if not password_file.exists():
    password_file.write_text(secrets.token_urlsafe(30)+'\n')
    password_file.chmod(0o600)
keystore = SIGN/'release.jks'
if not keystore.exists():
    run([JAVA/'keytool','-genkeypair','-keystore',keystore,'-storetype','JKS','-alias','public-tv',
         '-storepass:file',password_file,'-keypass:file',password_file,'-keyalg','RSA','-keysize','2048',
         '-validity','10000','-dname','CN=Public TV Local Build, OU=Local Build, O=Personal, C=CN'])
    keystore.chmod(0o600)
apk = args.output or DIST/('Public-TV-Android4.4-v'+version+'.apk')
apk=apk.resolve();apk.parent.mkdir(parents=True,exist_ok=True)
signer = [JAVA/'java','-jar',BT/'lib/apksigner.jar']
run(signer+['sign','--ks',keystore,'--ks-key-alias','public-tv','--ks-pass','file:'+str(password_file),
            '--min-sdk-version','19','--v1-signing-enabled','true',
            '--v2-signing-enabled','true','--v4-signing-enabled','false','--out',apk,aligned])
run(signer+['verify','--verbose','--print-certs','--min-sdk-version','19',apk])
run([BT/'zipalign','-c','4',apk])
apk.chmod(0o644)
digest = hashlib.sha256(apk.read_bytes()).hexdigest()
(apk.parent/(apk.name+'.sha256')).write_text(digest+'  '+apk.name+'\n')
print('APK:',apk,'\nSHA256:',digest)
