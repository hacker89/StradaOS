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
import android.content.res.Resources;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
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
    /** 高德 widget 点击回调：由 Main 决定弹卡片输入层还是直接执行纯地图操作。 */
    interface CardActions {
        void onSearch();
        void onPoi(String kind);
        void onZoom(int dir);
        void onMute();
    }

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
    private CardActions actions;
    private Resources amapRes;
    /** 高德资源 id 解析状态：-1 未知，0 可用，1 全部失效（高德升级换布局）。P1③ 兜底用。 */
    private int idsState = -1;

    void setActions(CardActions a) { actions = a; }

    /**
     * 关键：act.getResources().getIdentifier(name, "id", "com.autonavi.amapauto")
     * 对外部 APK 返回 0（资源表不属于我们）。必须用高德的 package context 取资源 id。
     */
    private Resources amapResources() {
        if (amapRes == null) {
            try {
                amapRes = act.createPackageContext(AMAP_PKG, 0).getResources();
            } catch (Throwable e) {
                amapRes = act.getResources();
            }
        }
        return amapRes;
    }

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

    /**
     * P2④ provider 校验：id 指向的 widget 必须确实属于高德。
     * 仅判 getAppWidgetInfo(id)!=null 不够——id 可能被系统回收后分给别的 widget，
     * 那样 attach() 会把别人的 RemoteViews 当高德卡片显示。
     */
    private boolean isAmapWidget(AppWidgetManager mgr, int id) {
        try {
            android.appwidget.AppWidgetProviderInfo info = mgr.getAppWidgetInfo(id);
            if (info == null || info.provider == null) return false;
            String pkg = info.provider.getPackageName();
            if (!AMAP_PKG.equals(pkg)) return false;
            String cls = info.provider.getClassName();
            return PROVIDER_BIG.getClassName().equals(cls) || PROVIDER_SMALL.getClassName().equals(cls);
        } catch (Throwable e) {
            return false;
        }
    }

    /** 授权界面返回后调用：检查 requestBind() 落盘的 widget id 是否已生效且属于高德。 */
    boolean tryAdopt(SharedPreferences p) {
        int id = p.getInt(PREF_ID, -1);
        if (id < 0) return false;
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(act);
            if (mgr == null || !isAmapWidget(mgr, id)) return false;
            widgetId = id;
            bound = true;
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 请求用户确认绑定（普通桌面无 BIND_APPWIDGET 时走这里）。 */
    boolean requestBind() {
        if (!installed()) return false;
        ensureHost();
        int id = host.allocateAppWidgetId();
        widgetId = id;
        // 授权成功后该 id 指向高德 widget，attach()/tryAdopt() 用 getAppWidgetInfo 校验即可。
        prefs.edit().putInt(PREF_ID, id).apply();
        // ACTION_BIND_APPWIDGET 是框架隐藏常量，公开 API 未暴露，直接用官方字符串值。
        // 关键：必须同时带 EXTRA_APPWIDGET_PROVIDER，否则 AllowBindAppWidgetActivity 对话框
        // 里「微件」为空，点「创建」也不会真正绑定（Android 12 实测确认）。
        Intent i = new Intent("android.appwidget.action.APPWIDGET_BIND");
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, PROVIDER_BIG);
        try {
            act.startActivityForResult(i, REQ_BIND);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "requestBind", e);
            try { host.deleteAppWidgetId(id); } catch (Throwable ignored) { }
            widgetId = -1;
            prefs.edit().remove(PREF_ID).apply();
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
            // 注意：不能用 getAppWidgetIds(高德provider) 反查——Android 12 起该 API 只允许查询
            // 属于调用者自己包的 provider，查高德会抛 SecurityException。改为信任 requestBind()
            // 落盘的 id，用 getAppWidgetInfo(id) 校验它是否已授权绑定成功。
            if (id >= 0 && isAmapWidget(mgr, id)) {
                widgetId = id;
                bound = true;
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

    /**
     * 高德 widget 的按钮都是它自己写死的 PendingIntent（搜索会直接拉起高德 Activity）。
     * RemoteViews.OnClickHandler 在 Android 4.2 与新 SDK 的签名不一致，改用透明触摸层按
     * 高德控件实际命中区域拦截；不命中时把事件交回 widget，地图拖动/导航点击不受影响。
     */
    View touchLayer() {
        View v = new View(act);
        final int[] hit = new int[1];
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View vw, MotionEvent e) {
                if (actions == null || hostView == null) return false;
                int a = e.getAction();
                if (a == MotionEvent.ACTION_DOWN) {
                    hit[0] = hitId(e);
                    return hit[0] != 0;
                }
                if (hit[0] == 0) return false;
                if (a == MotionEvent.ACTION_UP) {
                    dispatch(hit[0]);
                    hit[0] = 0;
                    return true;
                }
                if (a == MotionEvent.ACTION_CANCEL) { hit[0] = 0; return true; }
                return true;
            }
        });
        return v;
    }

    private int hitId(MotionEvent e) {
        Resources r = amapResources();
        // P1③ 兜底：高德升级若换了布局 id，三个关键容器 id 会全部解析不到。
        // 此时绝不能返回 0（会穿透到高德 App），改为任意点击都弹我们的通用输入层（code 7）。
        if (idsState < 0) {
            int a = r.getIdentifier("widget_set_destination_container", "id", AMAP_PKG);
            int b = r.getIdentifier("park_container", "id", AMAP_PKG);
            int c = r.getIdentifier("oil_container", "id", AMAP_PKG);
            idsState = (a == 0 && b == 0 && c == 0) ? 1 : 0;
        }
        if (idsState == 1) return 7;
        if (inside(r, e, "widget_set_destination_container")) return 1;
        if (inside(r, e, "park_container")) return 2;
        if (inside(r, e, "oil_container")) return 3;
        if (inside(r, e, "zoom_in") || inside(r, e, "blank_zoom_in")) return 4;
        if (inside(r, e, "zoom_out") || inside(r, e, "blank_zoom_out")) return 5;
        if (inside(r, e, "ll_audio_widget_mute_switch")) return 6;
        return 0;
    }

    private boolean inside(Resources r, MotionEvent e, String name) {
        int id = r.getIdentifier(name, "id", AMAP_PKG);
        if (id == 0) return false;
        View child = hostView.findViewById(id);
        if (child == null || child.getVisibility() != View.VISIBLE) return false;
        // getHitRect() 给的是相对「直接父控件」的坐标，而触摸层铺在 amapWrap 上，
        // e.getX()/getY() 是相对触摸层（≈hostView）的坐标，两者不在同一坐标系，
        // 命中判断会整体错位。改用全局可见矩形 + getRawX/getRawY，与父层嵌套无关。
        Rect rect = new Rect();
        if (!child.getGlobalVisibleRect(rect)) return false;
        return rect.contains((int) e.getRawX(), (int) e.getRawY());
    }

    private void dispatch(int code) {
        switch (code) {
            case 1: actions.onSearch(); break;
            case 2: actions.onPoi("停车场"); break;
            case 3: actions.onPoi("加油站"); break;
            case 4: actions.onZoom(1); break;
            case 5: actions.onZoom(-1); break;
            case 6: actions.onMute(); break;
            case 7: actions.onSearch(); break; // 资源 id 全失效时的通用兜底：弹输入层，不穿透
            default: break;
        }
    }

    /** 把视图铺满卡片。 */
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
        amapRes = null;
        idsState = -1;
        prefs.edit().remove(PREF_ID).apply();
    }
}
