package com.stradaos.launcher;

import android.content.Context;
import android.view.KeyEvent;

/**
 * 本地/第三方音乐 app 命令分组（按 app 分组的命令层）。
 * Android 4.2 无 MediaSession：真正的 media key 由 Main 的 sendMediaKey / NowPlaying
 * 隐藏 RCD 执行；这里负责命令语义归一 + 上总线，便于以后整体切广播架构。
 */
final class mediaCommand {
    private mediaCommand() { }

    static String keyToCommand(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? "next"
                : keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? "prev"
                : keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ? "play"
                : keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE ? "pause" : "toggle";
    }

    static void key(Context ctx, int keyCode, String source) {
        carCommand.bus(ctx, keyToCommand(keyCode), source == null ? "music" : source, null);
    }
}
