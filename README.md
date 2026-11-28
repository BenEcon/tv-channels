# 看电视 · Android 4.4

一个适合旧电视和遥控器的原生直播应用，以及可独立维护的公共频道库。当前为 **1.1 测试版**，尚待实体电视验证。

![看电视图标与电视桌面横幅](branding/preview.png)

安装包在本仓库 **Releases** 页面。下载 `Public-TV-Android4.4-v1.1.apk`，通过 U 盘安装，或用 `adb install -r` 覆盖安装。最低系统 Android 4.4 / API19，不要求触摸屏。应用名称为「看电视」，包名 `app.publictv.tv`，可与看剧、投屏应用同时安装。

1.1 新增图标、电视桌面横幅和遥控器界面；补充 CCTV-1 等直播频道，支持“中央一台”等中文别名搜索。可覆盖安装 1.0 并保留收藏。图形源码见 [branding](branding/README.md)。

详细步骤见 [安装说明](安装说明.md)，测试范围见 [验证记录](验证记录.md)。

![Android 4.4 实际视图布局快照](branding/home-layout-api19.png)

## 当前频道

默认库 revision 3 收录 **46 个直播频道、62 条线路**，包括 CCTV-1 至 CCTV-16、CCTV-4 欧洲版、CGTN 多语种以及部分卫视和地方台。完整名单见 [channels.json](channels.json)。本次新增 22 个频道，并移除原库中 12 个已冻结的频道，保留现存频道的 ID 和编号。

另外提供 **12 个央视官网入口**：在左侧「央视官网 ↗」打开，明确使用系统浏览器观看；搜索只有官网入口的频道时也会显示入口。CCTV-5+、CCTV-17 暂无通过本次复测的直播放源；部分仅有 MP2 音轨的频道也提供官网备用。网页入口不会混入 M3U 直播列表，Android 4.4 自带的旧浏览器可能无法播放官网。

**音频兼容性：**优先安排 H.264/AAC 线路；部分央视补充线路为 H.264/MP2，需要电视系统解码器支持。CCTV-1 当前是这种线路，桌面抽样有画面，但目标电视的声音尚未验收。每条线路名称和频道来源说明会标明限制。

本次核验了用户提供的 135 个候选地址与 GitHub 新发现的 247 个候选地址，最终新增 38 条线路。检查不仅请求播放列表，还验证视频分片、持续推进、编码和台标；排除录播、冻结分片、测试卡、错标、只有音频和仅 4K HEVC 的候选。过程和筛选结论见 [源核验报告](reports/source-audit-2026-11-28.md)。

GitHub 资源来自 `iptv-org/iptv`、`Free-TV/IPTV`、`imDazui/Tvlist-awesome-m3u-m3u8` 和 `fanmingming/live` 等公开目录。目录的标注不代表正确或始终可用；实际收录地址保存了来源。节目和链接可用性受播出安排、地区、网络及设备解码能力影响。本仓库只维护链接与播放器，不托管节目。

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
python3 scripts/check_streams.py --live --output health.json
python3 -m unittest discover -s tests -v
```

`bump` 增加 revision、填写更新时间并重新生成 M3U。修改通过 GitHub 合并到 `main` 后，电视即可更新，无需重新生成 APK。检查失败应先复测并区分地区限制、停播、失效；不要因一次超时批量删除频道。

CI 在提交和 PR 中检查目录格式和 M3U 一致性。另有每日线路检查及手动运行入口，结果保存在 Actions 的 `stream-health` 工件中，不会自动改写频道库。`--live` 还会等待至少两个分片周期并检查序号推进，用于发现冻结媒体；它不能自动辨别画面中的错误台标、测试卡或循环节目，这些仍需人工复核。测试不等于实体电视播放或长期稳定性认证。

可选 `aliases` 是搜索别名字符串。可选 `web_channels` 保存央视官网直播页（仅允许 `https://tv.cctv.com/live/.../`），由 1.1 显示为浏览器入口，旧版会忽略此字段。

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

生成 `dist/Public-TV-Android4.4-v1.1.apk` 和 SHA-256。可通过 `TV_SDK_ROOT`、`TV_DEPS_ROOT` 指定已有 SDK 与依赖目录。

应用自身代码以 API19 的 `android.jar` 编译，使用 ExoPlayer 2.19.1、Conscrypt 2.5.2 和补充公开根证书；Java lambda 经 R8 降级。单 DEX035、v1/v2 签名，支持 armeabi-v7a / arm64-v8a / x86 / x86_64。播放依赖设备系统解码器，无独立 H.265 软件解码器。

首次构建生成本机签名密钥于 `android/.signing/`，该目录被 Git 忽略。保留并备份密钥才能继续发布可覆盖安装的版本。自行构建的新签名不能覆盖仓库发布版。

## 验证与许可

初次网络与编码检查记录在 [reports/initial-stream-check.json](reports/initial-stream-check.json)，安装、播放与更新测试见 [验证记录.md](验证记录.md)。模拟器测试不能替代实体电视的硬件解码、声音和遥控器固件验证。

本项目新增代码按 MIT 许可发布；频道链接及事实性元数据按 CC0 提供。第三方库保留其原许可，见 `android/assets/THIRD_PARTY_NOTICES.txt`。
