# API19 instrumentation

测试 APK 与应用使用同一本机签名。不要在个人电视上运行测试，测试会清理此应用的频道缓存、设置与收藏；请使用专用 Android 4.4 / API19 模拟器。

```sh
python3 android/tools/build.py
python3 android/emulator-tests/build.py
python3 android/emulator-tests/fixture_server.py
```

最后一条在前台运行 FFmpeg 连续生成的 H.264 Baseline 无音轨测试直播，仅监听本机 `127.0.0.1:18769`。要求本机有 `ffmpeg`。QEMU 来宾通过 `10.0.2.2:18769` 访问；其他虚拟机可能需要修改测试代码中的主机地址。

无音轨测试验证连续视频和切线，不验证声音。带音频环境可加 `--with-audio` 生成 AAC 音轨。本次 QEMU 的 `-audiodev none` 环境出现音频时钟停滞，带 AAC 的持续播放验收未通过，不能将无音轨结果当作音画播放通过。

另一个终端执行：

```sh
adb install -r dist/Public-TV-Android4.4-v1.0.apk
adb install -r android/emulator-tests/build/Public-TV-tests.apk
adb shell am instrument -w -e class 'app.publictv.tv.tests.LiveTvTest#testCatalogAtomicUpdateAndRecovery,app.publictv.tv.tests.LiveTvTest#testGithubTlsUpdate,app.publictv.tv.tests.LiveTvTest#testMirrorTlsUpdate,app.publictv.tv.tests.LiveTvTest#testFavoritePersistsAndNavigation,app.publictv.tv.tests.LiveTvTest#testHlsFallbackLifecycleAndRemote' app.publictv.tv.tests/android.test.InstrumentationTestRunner
```

真实公网频道探测用 `testLiveCctvDecodes`、`testLiveCgtnDecodes`、`testLiveLocalChannelDecodes` 单独运行。它们会依赖网络、节目和模拟器解码器，不能作为所有设备上都必须成功的离线单元测试。失败如实记录，不以网络请求成功代替解码成功。

`TV_SDK_ROOT` 可以指向已有 SDK。测试通过独立 instrumentation APK 观察真实播放器帧计数和播放时钟，不在发布 APK 中加入测试接口或跳过 TLS 校验。
