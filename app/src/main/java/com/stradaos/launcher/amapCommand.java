package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;

/**
 * 高德地图(app)命令分组（按 app 分组的命令层）。
 * 缩放/静音/搜索都通过高德 own-package 广播或 schema，不在本 APK 内绘制地图。
 */
final class amapCommand {
    private static final String AMAP_PKG = "com.autonavi.amapauto";
    private static final String AMAP_RECEIVER = "com.autonavi.amapauto.widget.framework.AutoWidgetReceiver";
    private static final String ZOOM_IN = "com.autonavi.amapauto.AUTO_WIDGET_ZOOM_IN";
    private static final String ZOOM_OUT = "com.autonavi.amapauto.AUTO_WIDGET_ZOOM_OUT";
    private static final String MUTE = "com.autonavi.amapauto.AUTO_WIDGET_AUDIO_LOGIC_SWITCH";

    private amapCommand() { }

    /** 缩放/静音完全在高德内部完成，不打开高德 Activity。 */
    static boolean action(Context ctx, String command) {
        String a = ZOOM_IN.equals(command) ? ZOOM_IN
                : ZOOM_OUT.equals(command) ? ZOOM_OUT
                : MUTE.equals(command) ? MUTE : null;
        if (a == null) return false;
        try {
            Intent i = new Intent(a);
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
    static boolean search(Context ctx, String keyword) {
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
