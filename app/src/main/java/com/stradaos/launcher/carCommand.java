package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;

/**
 * 车机外部控制命令层。
 *
 * 设计目标：把 FM / 蓝牙 / 音乐 / 高德卡片的「控制外部 APK」全部收到这里，
 * 统一先发广播（com.stradaos.launcher.CAR_MEDIA_COMMAND），再按当前车机实际
 * 能力选择 startService / 音频焦点 / Activity 兜底。以后若把刷机包内其它 APK
 * 全改成广播方式，只需在本类里换掉 legacy 分支，不需要动 Main 和 widget 逻辑。
 */
final class carCommand {
    /** 统一广播总线：后续系统 APK 改造后可直接收这条广播。 */
    static final String BUS = "com.stradaos.launcher.CAR_MEDIA_COMMAND";
    static final String EXTRA_COMMAND = "command"; // next/prev/play/pause/toggle/zoom_in/zoom_out/mute/search
    static final String EXTRA_SOURCE = "source";   // fm/bt/music/amap
    static final String EXTRA_KEYWORD = "keyword";

    private static final String FM_PKG = "com.clw.fmam";
    private static final String FM_SERVICE = "com.clw.fmam.RadioService";
    private static final String FM_NEXT = "com.clw.fmam.ACITON_NEXT_STATION"; // 厂商原始 typo
    private static final String FM_PREV = "com.clw.fmam.ACTION_PREV_STATION";

    private static final String AMAP_PKG = "com.autonavi.amapauto";
    private static final String AMAP_RECEIVER = "com.autonavi.amapauto.widget.framework.AutoWidgetReceiver";
    private static final String AMAP_ZOOM_IN = "com.autonavi.amapauto.AUTO_WIDGET_ZOOM_IN";
    private static final String AMAP_ZOOM_OUT = "com.autonavi.amapauto.AUTO_WIDGET_ZOOM_OUT";
    private static final String AMAP_MUTE = "com.autonavi.amapauto.AUTO_WIDGET_AUDIO_LOGIC_SWITCH";

    private static final AudioManager.OnAudioFocusChangeListener FM_FOCUS =
            new AudioManager.OnAudioFocusChangeListener() {
                public void onAudioFocusChange(int focusChange) { }
            };
    private static boolean fmFocusHeld;

    private carCommand() { }

    /** 所有外部命令都先上总线，便于以后整体切广播架构。 */
    static void bus(Context ctx, String command, String source, String keyword) {
        try {
            Intent i = new Intent(BUS);
            i.putExtra(EXTRA_COMMAND, command);
            i.putExtra(EXTRA_SOURCE, source);
            if (!TextUtils.isEmpty(keyword)) i.putExtra(EXTRA_KEYWORD, keyword);
            ctx.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    // ───────────────────────── FM ─────────────────────────

    /** FMAM 把 next/prev 注册在 RadioService 的 intent-filter 上：广播 + startService 双发。 */
    static boolean fmSeek(Context ctx, int dir) {
        String action = dir > 0 ? FM_NEXT : FM_PREV;
        bus(ctx, dir > 0 ? "next" : "prev", "fm", null);
        boolean sent = false;
        try {
            ctx.sendBroadcast(new Intent(action).setPackage(FM_PKG));
            sent = true;
        } catch (Throwable ignored) { }
        try {
            Intent s = new Intent(action);
            s.setComponent(new ComponentName(FM_PKG, FM_SERVICE));
            ctx.startService(s);
            sent = true;
        } catch (Throwable ignored) { }
        return sent;
    }

    /**
     * FM 播放/暂停。FMAM 没有公开的 pause action；用音频焦点触发它自己的
     * OnAudioFocusChangeListener（AUDIOFOCUS_LOSS → stopRadio），再 stopService。
     * 恢复时先放弃焦点，再 startService（FMAM 会重新 requestAudioFocus）。
     * @param playing 当前是否正在播 FM
     * @return 切换后的播放状态
     */
    static boolean fmToggle(Context ctx, boolean playing) {
        bus(ctx, playing ? "pause" : "play", "fm", null);
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (playing) {
            if (am != null) {
                try {
                    int r = am.requestAudioFocus(FM_FOCUS, AudioManager.STREAM_MUSIC,
                            AudioManager.AUDIOFOCUS_GAIN);
                    fmFocusHeld = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                } catch (Throwable ignored) { }
            }
            try {
                Intent s = new Intent();
                s.setComponent(new ComponentName(FM_PKG, FM_SERVICE));
                ctx.stopService(s);
            } catch (Throwable ignored) { }
            return false;
        }
        releaseFmFocus(ctx);
        try {
            Intent s = new Intent();
            s.setComponent(new ComponentName(FM_PKG, FM_SERVICE));
            ctx.startService(s);
        } catch (Throwable ignored) { }
        return true;
    }

    /** 切到其它音源时释放我们为暂停 FM 持有的焦点，避免挡住蓝牙/音乐。 */
    static void releaseFmFocus(Context ctx) {
        if (!fmFocusHeld) return;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.abandonAudioFocus(FM_FOCUS);
        } catch (Throwable ignored) { }
        fmFocusHeld = false;
    }

    // ───────────────────────── 蓝牙 / 音乐 ─────────────────────────

    /** 上总线即可；实际切歌仍由 Main 里的 BtBridge / MediaWatcher / sendMediaKey 执行。 */
    static void mediaKey(Context ctx, int keyCode, String source) {
        String cmd = keyCode == android.view.KeyEvent.KEYCODE_MEDIA_NEXT ? "next"
                : keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS ? "prev" : "toggle";
        bus(ctx, cmd, source, null);
    }

    // ───────────────────────── 高德卡片 ─────────────────────────

    /** 缩放/静音完全在高德内部完成，不打开高德 Activity。 */
    static boolean amapAction(Context ctx, String command) {
        bus(ctx, command, "amap", null);
        String action = AMAP_ZOOM_IN.equals(command) ? AMAP_ZOOM_IN
                : AMAP_ZOOM_OUT.equals(command) ? AMAP_ZOOM_OUT
                : AMAP_MUTE.equals(command) ? AMAP_MUTE : null;
        if (action == null) return false;
        try {
            Intent i = new Intent(action);
            i.setComponent(new ComponentName(AMAP_PKG, AMAP_RECEIVER));
            ctx.sendBroadcast(i);
            return true;
        } catch (Throwable ignored) { }
        return false;
    }

    /**
     * 卡片搜索确认后把关键词交给高德。POI 结果和路线必须高德自己算，
     * 高德未开放 widget 内绘制结果列表的 API，因此结果页仍会打开高德。
     */
    static boolean amapSearch(Context ctx, String keyword) {
        bus(ctx, "search", "amap", keyword);
        if (TextUtils.isEmpty(keyword)) return false;
        try {
            String url = "androidauto://searchBase?sourceApplication=StradaOS&keyword="
                    + Uri.encode(keyword) + "&timestamp=" + System.currentTimeMillis();
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setPackage(AMAP_PKG);
            i.addCategory(Intent.CATEGORY_DEFAULT);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Throwable ignored) { }
        return false;
    }
}
