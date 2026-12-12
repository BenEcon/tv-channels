package app.publictv.tv;

import android.app.Activity;
import android.app.AlertDialog;

/** Advice remains available with the remote even when no stream can start. */
final class PlaybackHelp {
    static final String TEXT = "播放卡顿时，按菜单进入「本机线路检测」，实测每条线路下载完整分片的速度。也可在设置 → 播放偏好中检测 CCTV-1、CCTV-5。北京移动 IPv6 仅为试播候选，需家中网络支持；返回 403 表示当前网络未获入口访问许可。\n\n"
            + "菜单 → 播放诊断可查看缓冲、实际格式和丢帧。反复卡顿且无可用备用线路时会停止等待，保留重试、检测和官网入口。\n\n"
            + "先在首页更新频道；播放时按左右键换线。画质偏好只对多清晰度线路有效，无法把单画质高清源转成低清。\n\n"
            + "官网：从「央视官网」选择频道。旧浏览器可能无法播放；可在电脑打开 tv.cctv.com，通过 HDMI 接电视。\n\n"
            + "手机：使用官方央视影音或央视频；投屏取决于节目权限和接收设备，不能保证每个频道支持。\n\n"
            + "电视：可向当地运营商咨询 IPTV 或有线电视，使用配套机顶盒观看。频道和费用以当地服务为准。\n\n"
            + "截至2026年11月29日，央视影音官网标明当前安卓版最低 Android 5.0；央视频TV版需在设备官方应用商店查询兼容性。Android 4.4 不能保证可安装。\n\n"
            + "官方信息：app.cctv.com";
    static AlertDialog show(Activity activity) {
        return TvUi.show(activity,new AlertDialog.Builder(activity).setTitle("央视卡顿与观看方案")
                .setMessage(TEXT).setPositiveButton("知道了", null));
    }
}
