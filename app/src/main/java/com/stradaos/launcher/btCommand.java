package com.stradaos.launcher;

import android.content.Context;

/**
 * 蓝牙音乐 app 命令分组（按 app 分组的命令层）。
 * 车机蓝牙音乐的切歌/播放最终经 media key（AUDIOFOCUS / MEDIA_BUTTON_INTERNAL）下发，
 * 由 BtBridge 监听连接状态、Main.sendMediaKey 执行；这里做语义归一 + 上总线。
 * 后续若要把 com.clw.btmusic.* 广播直接下沉到本类，只需改这里，不动 Main。
 */
final class btCommand {
    private btCommand() { }

    /** 蓝牙音乐 next/prev/play/pause：交给媒体键通道（curSource=bt）。 */
    static void key(Context ctx, int keyCode) {
        mediaCommand.key(ctx, keyCode, "bt");
    }
}
