# 应用图标

深蓝底、薄荷绿电视轮廓、白色播放键与暖黄色直播指示点。电视横幅包含「看电视」名称。

图形源文件为 [`generate_icons.py`](../android/tools/generate_icons.py)，使用 Pillow 绘制；修改几何坐标或配色即可重新生成。字形使用本机中文字体，字体文件不随项目分发。

```sh
python3 -m venv /tmp/public-tv-icons
/tmp/public-tv-icons/bin/pip install Pillow
/tmp/public-tv-icons/bin/python android/tools/generate_icons.py --font "/path/to/chinese-font.ttf"
```

macOS 默认使用系统 `STHeiti Medium.ttc`，可以省略 `--font`。字体不同可能导致横幅字形略有差异。普通 APK 构建直接使用已提交的 PNG，不需要字体或 Pillow。

- `app-icon.png`：512 × 512 预览图。
- `preview.png`：图标与电视横幅合览。
- `android/res/mipmap-*/ic_launcher.png`：48、72、96、144、192 px 图标，兼容 API19。
- `android/res/drawable-xhdpi/tv_banner.png`：320 × 180 px 电视横幅。

横幅尺寸与密度依据 [Android TV 文档](https://developer.android.com/training/tv/get-started/create#banner)。
