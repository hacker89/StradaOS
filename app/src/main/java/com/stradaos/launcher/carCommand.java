package com.stradaos.launcher;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

/**
 * 车机外部控制命令层 —— 统一门面（Facade）。
 *
 * 架构（V13 起按 app 分组，广播只是传输方式之一，不是全部）：
 *   fmCommand     → FMAM 收音机（startService + 音频焦点）
 *   amapCommand   → 高德地图（own-package 广播 + schema）
 *   mediaCommand  → 音乐 app（media key）
 *   btCommand     → 蓝牙音乐 app（media key + BtBridge）
 * 所有命令先上总线 com.stradaos.launcher.CAR_MEDIA_COMMAND，便于以后整体切广播架构；
 * 但每个 app 的通道组合不同，不能只用广播统一（Service action / 音频焦点 / 需返回值等）。
 * Main 与 widget 只依赖本门面，不直接触碰各 app 的实现细节。
 */
final class carCommand {
    /** 统一广播总线：后续系统 APK 改造后可直接收这条广播。 */
    static final String BUS = "com.stradaos.launcher.CAR_MEDIA_COMMAND";
    static final String EXTRA_COMMAND = "command"; // next/prev/play/pause/toggle/zoom_in/zoom_out/mute/search
    static final String EXTRA_SOURCE = "source";   // fm/bt/music/amap
    static final String EXTRA_KEYWORD = "keyword";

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

    // ── 门面委托：保持 Main 现有调用点不变 ──

    static boolean fmSeek(Context ctx, int dir) {
        bus(ctx, dir > 0 ? "next" : "prev", "fm", null);
        return fmCommand.seek(ctx, dir);
    }

    static boolean fmToggle(Context ctx, boolean playing) {
        bus(ctx, playing ? "pause" : "play", "fm", null);
        return fmCommand.toggle(ctx, playing);
    }

    static void releaseFmFocus(Context ctx) {
        fmCommand.releaseFocus(ctx);
    }

    /** FM 播放状态探测（best-effort，null=用内部状态）。 */
    static Boolean fmPlaying(Context ctx) {
        return fmCommand.queryPlaying(ctx);
    }

    static void mediaKey(Context ctx, int keyCode, String source) {
        mediaCommand.key(ctx, keyCode, source);
    }

    static void btKey(Context ctx, int keyCode) {
        btCommand.key(ctx, keyCode);
    }

    static boolean amapAction(Context ctx, String command) {
        bus(ctx, command, "amap", null);
        return amapCommand.action(ctx, command);
    }

    static boolean amapSearch(Context ctx, String keyword) {
        bus(ctx, "search", "amap", keyword);
        return amapCommand.search(ctx, keyword);
    }
}
