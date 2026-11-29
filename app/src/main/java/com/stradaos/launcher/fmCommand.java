package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.media.AudioManager;
import android.os.IBinder;

/**
 * FMAM 收音机控制（按 app 分组的命令层）。
 *
 * 车机实测环境：FMAM(com.clw.fmam) 把 next/prev 注册在 RadioService 的 intent-filter，
 * 必须 startService；播放/暂停 FMAM 没有公开 action。
 *
 * 关于「真 binder 接口」：反编译 FMAM 确认 RadioService.ServiceBinder 继承 android.os.Binder
 * 但未实现 AIDL（无 onTransact/queryLocalInterface），startRadio(StartType)/stopRadio() 是
 * 进程内直接调用；跨进程 bindService 拿到的 IBinder 无法转型，外部 APK 调不到。
 * 因此播放/暂停继续用音频焦点触发 FMAM 自己的 AUDIOFOCUS_LOSS→stopRadio；这是该 FMAM
 * 版本下唯一可靠、且不修改 system app 的办法。同时用 bindService+反射 isRadioPlaying()
 * 作为播放状态探测（失败静默回退到内部状态猜测）。
 */
final class fmCommand {
    private static final String FM_PKG = "com.clw.fmam";
    private static final String FM_SERVICE = "com.clw.fmam.RadioService";
    private static final String FM_NEXT = "com.clw.fmam.ACITON_NEXT_STATION"; // 厂商原始 typo
    private static final String FM_PREV = "com.clw.fmam.ACTION_PREV_STATION";

    private static final AudioManager.OnAudioFocusChangeListener FOCUS =
            new AudioManager.OnAudioFocusChangeListener() {
                public void onAudioFocusChange(int f) { }
            };
    private static boolean focusHeld;

    private fmCommand() { }

    /** next/prev：广播 + startService 双发（一个可能被系统拦，另一个兜底）。 */
    static boolean seek(Context ctx, int dir) {
        String action = dir > 0 ? FM_NEXT : FM_PREV;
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
     * 播放/暂停切换。
     * @param playing 当前是否正在播 FM
     * @return 切换后的播放状态
     */
    static boolean toggle(Context ctx, boolean playing) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (playing) {
            if (am != null) {
                try {
                    int r = am.requestAudioFocus(FOCUS, AudioManager.STREAM_MUSIC,
                            AudioManager.AUDIOFOCUS_GAIN);
                    focusHeld = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                } catch (Throwable ignored) { }
            }
            try {
                Intent s = new Intent();
                s.setComponent(new ComponentName(FM_PKG, FM_SERVICE));
                ctx.stopService(s);
            } catch (Throwable ignored) { }
            return false;
        }
        releaseFocus(ctx);
        try {
            Intent s = new Intent();
            s.setComponent(new ComponentName(FM_PKG, FM_SERVICE));
            ctx.startService(s);
        } catch (Throwable ignored) { }
        return true;
    }

    /** 切到其它音源时释放为暂停 FM 持有的焦点，避免挡住蓝牙/音乐。 */
    static void releaseFocus(Context ctx) {
        if (!focusHeld) return;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.abandonAudioFocus(FOCUS);
        } catch (Throwable ignored) { }
        focusHeld = false;
    }

    /**
     * 探测 FMAM 是否真在播放：bindService 拿 IBinder，反射调用 isRadioPlaying()。
     * 因 ServiceBinder 不是 AIDL stub，这里只做 best-effort；失败返回 null 让调用方用内部状态。
     * 连接是异步的，这里用一次性 ServiceConnection + 短等待，避免阻塞主线程过久。
     */
    static Boolean queryPlaying(Context ctx) {
        final Object[] out = new Object[1];
        final Object lock = new Object();
        ServiceConnection conn = new ServiceConnection() {
            public void onServiceConnected(ComponentName name, IBinder service) {
                try {
                    java.lang.reflect.Method m = service.getClass().getMethod("isRadioPlaying");
                    Object rv = m.invoke(service);
                    out[0] = Boolean.valueOf(rv instanceof Boolean ? ((Boolean) rv).booleanValue() : false);
                } catch (Throwable ignored) { }
                synchronized (lock) { lock.notifyAll(); }
            }
            public void onServiceDisconnected(ComponentName name) {
                synchronized (lock) { lock.notifyAll(); }
            }
        };
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(FM_PKG, FM_SERVICE));
            if (!ctx.bindService(i, conn, Context.BIND_AUTO_CREATE)) return null;
            synchronized (lock) { lock.wait(300); }
            return out[0] instanceof Boolean ? (Boolean) out[0] : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { ctx.unbindService(conn); } catch (Throwable ignored) { }
        }
    }
}
