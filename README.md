# 看电视 · Android 4.4

一个适合旧电视和遥控器的原生直播应用，以及可独立维护的公共频道库。当前为 **1.0 测试版**，尚待实体电视验证。

安装包在本仓库 **Releases** 页面。下载 `Public-TV-Android4.4-v1.0.apk`，通过 U 盘安装，或用 `adb install -r` 覆盖安装。最低系统 Android 4.4 / API19，不要求触摸屏。应用名称为「看电视」，包名 `app.publictv.tv`，可与看剧、投屏应用同时安装。

详细步骤见 [安装说明](安装说明.md)，测试范围见 [验证记录](验证记录.md)。

## 首版频道

默认库收录 36 个频道、37 条线路：CCTV-4 中文国际欧洲版、CGTN 多语种与央视国际视频通讯社公开频道、内蒙古卫视，以及浙江、广东、湖北、甘肃、内蒙古地方台。完整名单见 [channels.json](channels.json)。

首版并非央视及地方台的完整全集。CCTV-1 等常见频道未找到经核对且适合长期直接播放的公开线路，因此暂未收录。一次检查可用不代表永久可用；节目版权、播出时段、地区和网络会影响实际播放。网页能免费看，也不意味着所有节目都提供可供第三方播放器长期使用的地址。

频道目录参考 [iptv-org/iptv](https://github.com/iptv-org/iptv)，逐条探测播放列表、视频分片和编码。保留来源信息，纠正发现的错误台名；不抓取付费账号、不破解 DRM、不加入运营商内网组播或含私人令牌的地址。频道和节目的权利属于各自权利人，本仓库只维护公开链接及播放器代码，不托管节目。

## 遥控器

| 操作 | 功能 |
|---|---|
| 首页方向键 / 确定 | 选台 / 播放 |
| 首页长按确定 | 收藏或取消收藏 |
| 播放时上 / 下 | 切换相邻频道 |
| 播放时确定 | 打开频道列表 |
| 播放时左 / 右 | 切换该台线路 |
| 播放时数字键 | 输入编号，约 1.3 秒后跳台 |
| 菜单 | 重试、选线、收藏、画质偏好、来源说明 |
| 返回 | 退出播放，回到频道首页 |

画质偏好默认为 720p；仅在频道提供多个清晰度时有效，不进行转码。若只有 1080p 线路，会尝试电视解码器可播放的原始画质。默认库已排除仅 4K 的候选线路。

## 从 GitHub 更新

电视端点「更新频道」即可读取最新频道库。自动更新默认开启，每隔至少 12 小时在打开应用时检查；这是频道库更新，不是 APK 自动升级。

```text
https://raw.githubusercontent.com/BenEcon/tv-channels/main/channels.json
```

默认地址失败时尝试 jsDelivr 镜像。镜像可能延迟，且 GitHub/CDN 在部分网络不可达。下载失败、空库、格式错误、版本倒退、不支持的应用版本等情况都会保留本地库；首次离线启动也有 APK 内置目录可选，实际观看仍需网络。设置可以替换为自己托管的 HTTPS 地址。自定义库应使用相同格式且版本号不低于本机，若内容改变必须提升版本号。

频道文件使用 `AtomicFile` 原子写入；APK 内置库和本地缓存取较新版本。更新渠道使用 HTTPS，保持证书链与主机名验证。收藏和上次观看记录保存在本机，正常覆盖安装保留。

## 维护频道

1. 编辑根目录 `channels.json`。频道 `id` 和 `number` 应保持稳定，收藏按 `id` 保存。
2. 添加公开 HLS 地址及可核实来源，核对台标、节目和编码。每台可有 1–8 条备用线路。
3. 执行以下命令并提交 `channels.json` 与 `channels.m3u`：

```sh
python3 scripts/catalog.py bump
python3 scripts/check_streams.py --output health.json
python3 -m unittest discover -s tests -v
```

`bump` 增加 revision、填写更新时间并重新生成 M3U。修改通过 GitHub 合并到 `main` 后，电视即可更新，无需重新生成 APK。检查失败应先复测并区分地区限制、停播、失效；不要因一次超时批量删除频道。

CI 在提交和 PR 中检查目录格式和 M3U 一致性。另有每日线路检查及手动运行入口，结果保存在 Actions 的 `stream-health` 工件中，不会自动改写频道库。这个探测验证网络媒体响应，不等于实体电视播放或长期稳定性认证。

字段示例：

```json
{
  "id": "example",
  "number": 100,
  "name": "示例电视台",
  "group": "地方台",
  "region": "所在省份",
  "source": "https://broadcaster.example/",
  "note": "来源和播出限制说明",
  "streams": [
    {"name": "公开线路 1", "url": "https://broadcaster.example/live.m3u8"}
  ]
}
```

示例域名不能播放，添加时应替换为实际核实的地址。仅允许 HTTP(S) 媒体地址；可选请求头只支持 `User-Agent`、`Referer`、`Origin`。

## 构建

macOS、Python 3、JDK 11；Apple Silicon 上旧 Google 打包工具需要 Rosetta。SDK 与依赖下载到仓库内，不修改全局 SDK。

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 11)
python3 android/tools/bootstrap.py
python3 android/tools/fetch_deps.py
python3 android/tools/build.py
```

生成 `dist/Public-TV-Android4.4-v1.0.apk` 和 SHA-256。可通过 `TV_SDK_ROOT`、`TV_DEPS_ROOT` 指定已有 SDK 与依赖目录。

应用自身代码以 API19 的 `android.jar` 编译，使用 ExoPlayer 2.19.1、Conscrypt 2.5.2 和补充公开根证书；Java lambda 经 R8 降级。单 DEX035、v1/v2 签名，支持 armeabi-v7a / arm64-v8a / x86 / x86_64。播放依赖设备系统解码器，无独立 H.265 软件解码器。

首次构建生成本机签名密钥于 `android/.signing/`，该目录被 Git 忽略。保留并备份密钥才能继续发布可覆盖安装的版本。自行构建的新签名不能覆盖仓库发布版。

## 验证与许可

初次网络与编码检查记录在 [reports/initial-stream-check.json](reports/initial-stream-check.json)，安装、播放与更新测试见 [验证记录.md](验证记录.md)。模拟器测试不能替代实体电视的硬件解码、声音和遥控器固件验证。

本项目新增代码按 MIT 许可发布；频道链接及事实性元数据按 CC0 提供。第三方库保留其原许可，见 `android/assets/THIRD_PARTY_NOTICES.txt`。
