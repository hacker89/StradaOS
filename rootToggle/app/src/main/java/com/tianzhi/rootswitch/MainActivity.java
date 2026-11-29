package com.tianzhi.rootswitch;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Root 开关（天之眼 AC8227 / Android 4.2）。
 * 只有一个开关按钮：打开写入本 app 私有目录 files/enabled="1"，关闭则删除该文件。
 * su 网关 (/system/xbin/su, 4755) 读该文件决定是否放行到 su.real。
 * 开关文件在本 app 私有目录，format /data 后自动消失（默认关）。
 * 开机自动关由系统 init.rc 的 sys.boot_completed 触发器删除该文件。
 */
public class MainActivity extends Activity {
    private static final String SWITCH_FILE = "enabled";
    private final Handler ui = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.main);

        final TextView status = (TextView) findViewById(R.id.status);
        Button toggle = (Button) findViewById(R.id.toggle);
        Button check = (Button) findViewById(R.id.check);

        refresh(status);

        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean now = isOn();
                boolean ok = setOn(!now);
                if (!ok) {
                    toast("开关写入失败");
                    return;
                }
                toast(!now ? "Root 已开启（重启后自动关闭）" : "Root 已关闭");
                refresh(status);
            }
        });

        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String r = runSuId();
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                toast(r);
                            }
                        });
                    }
                }).start();
            }
        });
    }

    private boolean isOn() {
        File f = new File(getFilesDir(), SWITCH_FILE);
        if (!f.isFile()) return false;
        try {
            byte[] b = new byte[16];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            if (n <= 0) return false;
            return "1".equals(new String(b, 0, n, "UTF-8").trim());
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean setOn(boolean on) {
        try {
            File dir = getFilesDir();
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            File f = new File(dir, SWITCH_FILE);
            if (on) {
                FileOutputStream out = new FileOutputStream(f, false);
                out.write("1".getBytes("UTF-8"));
                out.flush();
                out.close();
            } else {
                if (f.exists() && !f.delete()) return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 显示开关状态 + 实际执行 su -c id 的 uid 结果（不只看开关文件）。 */
    private void refresh(final TextView status) {
        String sw = isOn() ? "开" : "关";
        status.setText("Root 开关：" + sw + "\n正在检测实际权限…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String r = runSuId();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        status.setText("Root 开关：" + (isOn() ? "开" : "关")
                                + "\n当前权限：" + r
                                + "\n（开关重启后自动关闭）");
                    }
                });
            }
        }).start();
    }

    /** 执行 su -c id，返回 uid 行；失败返回错误说明。 */
    private String runSuId() {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            java.io.InputStream is = p.getInputStream();
            java.io.InputStream es = p.getErrorStream();
            byte[] out = readAll(is);
            byte[] err = readAll(es);
            int code = p.waitFor();
            String so = new String(out, "UTF-8").trim();
            String se = new String(err, "UTF-8").trim();
            if (code == 0 && so.length() > 0) {
                String uid = so;
                int i = so.indexOf(' ');
                if (i > 0) uid = so.substring(0, i);
                return uid + (uid.contains("uid=0") ? "（root）" : "（非 root）");
            }
            return se.length() > 0 ? se : (" su 退出码 " + code);
        } catch (Throwable t) {
            return "检测失败：" + t.getMessage();
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws Exception {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** 开机自动关：收到 BOOT_COMPLETED 删除开关文件（默认关）。 */
    public static class BootReceiver extends android.content.BroadcastReceiver {
        @Override
        public void onReceive(android.content.Context ctx, android.content.Intent intent) {
            try {
                File f = new File(ctx.getFilesDir(), SWITCH_FILE);
                if (f.isFile()) f.delete();
            } catch (Throwable ignored) { }
        }
    }
}
