package com.stradaos.launcher;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

/**
 * 高德车机版原生 widget 托管器。
 *
 * 背景：高德 9.1.0 的位图推送广播 action_internal_widget_auto_bitmap 使用
 * Intent.setPackage("com.autonavi.amapauto") 限定，只发给高德自己，外部应用无法接收。
 * 因此唯一能拿到高德地图画面的路径是用标准 AppWidgetHost 把高德的
 * AutoWidgetProvider 真正添加为桌面 widget —— 高德检测到 widget 已添加后，
 * 会把导航/巡航截图位图主动推进 widget_image，宿主视图随之刷新。
 *
 * 权限：bindAppWidgetIdIfAllowed 需要 BIND_APPWIDGET（系统签名/特权桌面），
 * 普通桌面返回 false，此时发 ACTION_BIND_APPWIDGET 让用户确认一次（按包名记录）。
 * 任何一步失败都返回 null，由调用方回退到内置 mapsforge 地图卡。
 */
final class amapCardHost {
    static final String TAG = "AmapCardHost";
    static final String AMAP_PKG = "com.autonavi.amapauto";
    // 4x3 provider：地图画面更大，最贴近首屏地图卡；2x3 作为备选。
    static final ComponentName PROVIDER_BIG = new ComponentName(AMAP_PKG, "com.autonavi.autowidget.AutoWidgetProvider");
    static final ComponentName PROVIDER_SMALL = new ComponentName(AMAP_PKG, "com.autonavi.autowidget.AutoWidgetProviderTwoXThree");
    static final int REQ_BIND = 8871;
    static final String PREF_ID = "amap_widget_id";
    private static final int HOST_ID = 20261129;

    private final Activity act;
    private final SharedPreferences prefs;
    private AppWidgetHost host;
    private AppWidgetHostView hostView;
    private int widgetId = -1;
    private boolean bound = false;

    amapCardHost(Activity a, SharedPreferences p) {
        act = a;
        prefs = p;
    }

    boolean installed() {
        try {
            act.getPackageManager().getPackageInfo(AMAP_PKG, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable e) {
            return false;
        }
    }

    private void ensureHost() {
        if (host == null) {
            host = new AppWidgetHost(act, HOST_ID);
            host.startListening();
        }
    }

    void start() { if (installed()) ensureHost(); }

    void stop() {
        if (host != null) {
            try { host.stopListening(); } catch (Throwable ignored) { }
            host = null;
        }
        hostView = null;
    }

    boolean isBound() { return bound && widgetId >= 0; }

    /** 请求用户确认绑定（普通桌面无 BIND_APPWIDGET 时走这里）。 */
    boolean requestBind() {
        if (!installed()) return false;
        ensureHost();
        int id = host.allocateAppWidgetId();
        widgetId = id;
        // ACTION_BIND_APPWIDGET 是框架隐藏常量，公开 API 未暴露，直接用官方字符串值。
        Intent i = new Intent("android.appwidget.action.APPWIDGET_BIND");
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        try {
            act.startActivityForResult(i, REQ_BIND);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "requestBind", e);
            try { host.deleteAppWidgetId(id); } catch (Throwable ignored) { }
            widgetId = -1;
            return false;
        }
    }

    /** 用户确认结果回来后调用。 */
    boolean onBindResult(int req, int res) {
        if (req != REQ_BIND || res != Activity.RESULT_OK || widgetId < 0) return false;
        bound = true;
        prefs.edit().putInt(PREF_ID, widgetId).apply();
        return true;
    }

    /**
     * 建立绑定并创建可加入卡片的 widget 视图。
     * @return 成功返回 AppWidgetHostView，失败返回 null（调用方回退 mapsforge）。
     */
    View attach(int wPx, int hPx) {
        if (!installed()) return null;
        try {
            ensureHost();
            AppWidgetManager mgr = AppWidgetManager.getInstance(act);
            if (mgr == null) return null;

            int id = prefs.getInt(PREF_ID, -1);
            if (id >= 0 && mgr.getAppWidgetInfo(id) != null) {
                widgetId = id;
                bound = true;
            } else {
                // 从系统反查已经授权给本宿主的 widget（授权回调可能没写回 prefs，例如被欢迎流程打断）。
                id = -1;
                for (ComponentName cn : new ComponentName[]{PROVIDER_BIG, PROVIDER_SMALL}) {
                    int[] ids = mgr.getAppWidgetIds(cn);
                    if (ids != null && ids.length > 0) { id = ids[0]; break; }
                }
                if (id >= 0 && mgr.getAppWidgetInfo(id) != null) {
                    widgetId = id;
                    bound = true;
                    prefs.edit().putInt(PREF_ID, id).apply();
                }
            }
            if (!bound) {
                // 没有已授权 widget：只有系统/特权桌面能直接绑定；否则需要先 requestBind()。
                id = host.allocateAppWidgetId();
                ComponentName pick = null;
                for (ComponentName cn : new ComponentName[]{PROVIDER_BIG, PROVIDER_SMALL}) {
                    if (mgr.bindAppWidgetIdIfAllowed(id, cn)) { pick = cn; break; }
                }
                if (pick == null) {
                    host.deleteAppWidgetId(id);
                    return null;
                }
                widgetId = id;
                bound = true;
                prefs.edit().putInt(PREF_ID, id).apply();
            }

            AppWidgetProviderInfo info = mgr.getAppWidgetInfo(widgetId);
            if (info == null) { bound = false; return null; }

            // 让高德按卡片尺寸渲染位图（RemoteViews 里的 ImageView 是 fill_parent）。
            Bundle opts = new Bundle();
            float d = act.getResources().getDisplayMetrics().density;
            int wDp = Math.max(80, Math.round(wPx / d));
            int hDp = Math.max(80, Math.round(hPx / d));
            opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp);
            opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp);
            opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp);
            opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp);
            try { mgr.updateAppWidgetOptions(widgetId, opts); } catch (Throwable ignored) { }

            hostView = host.createView(act, widgetId, info);
            hostView.setAppWidget(widgetId, info);
            return hostView;
        } catch (Throwable e) {
            Log.w(TAG, "attach failed", e);
            bound = false;
            return null;
        }
    }

    /** 高德 widget 的点击由高德自己的 PendingIntent 处理；这里只负责把视图铺满卡片。 */
    static FrameLayout.LayoutParams fill() {
        return new FrameLayout.LayoutParams(-1, -1);
    }

    void reset() {
        try {
            if (widgetId >= 0 && host != null) host.deleteAppWidgetId(widgetId);
        } catch (Throwable ignored) { }
        widgetId = -1;
        bound = false;
        hostView = null;
        prefs.edit().remove(PREF_ID).apply();
    }
}
