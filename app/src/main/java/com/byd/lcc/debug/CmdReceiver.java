package com.byd.lcc.debug;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 调试用广播桥：ADB 发广播 -> 进程内反射调用 BYD ADAS HAL -> 结果写 logcat/返回 data。
 * 命令：
 *   am broadcast -a com.byd.lcc.CMD -p com.byd.lcc.debug --es cmd ping
 *   --es cmd fields [--es prefix ADAS_]
 *   --es cmd read --es name ADAS_ASSIST_DRIVE_MODE_STATUS
 *   --es cmd write --es name ADAS_ASSIST_DRIVE_MODE_STATUS_SET --ei val 2
 *   --es cmd read --es id 0x32B0E030 (十六进制或十进制)
 */
public class CmdReceiver extends BroadcastReceiver {
    private static final String TAG = "LCCDBG";
    private static Context appCtx;

    private static boolean apiExemptTried = false;

    private static void tryExemptHiddenApi() {
        if (apiExemptTried) return;
        apiExemptTried = true;
        try {
            Class<?> vmr = Class.forName("dalvik.system.VMRuntime");
            Method getRuntime = vmr.getDeclaredMethod("getRuntime");
            Object rt = getRuntime.invoke(null);
            Method ex = vmr.getDeclaredMethod("setHiddenApiExemptions", String[].class);
            ex.setAccessible(true);
            ex.invoke(rt, (Object) new String[]{"L"});
            Log.i(TAG, "hiddenapi_exempt=ok");
        } catch (Throwable t) {
            Log.i(TAG, "hiddenapi_exempt=skip " + t);
        }
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        appCtx = ctx.getApplicationContext();
        tryExemptHiddenApi();
        String cmd = intent.getStringExtra("cmd");
        if (cmd == null) cmd = "ping";
        String result;
        try {
            result = handle(cmd, intent);
        } catch (Throwable t) {
            result = "ERR " + t.getClass().getName() + ": " + t.getMessage();
            Log.e(TAG, result, t);
        }
        Log.i(TAG, result);
        try {
            setResultCode(0);
            setResultData(result);
        } catch (Throwable ignored) {
        }
        saveResult(ctx, result);
    }

    private static void saveResult(Context ctx, String text) {
        try {
            File dir = ctx.getExternalFilesDir(null);
            if (dir != null) {
                dir.mkdirs();
                FileOutputStream fo = new FileOutputStream(new File(dir, "last_result.txt"));
                fo.write(text.getBytes(StandardCharsets.UTF_8));
                fo.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private String handle(String cmd, Intent in) throws Exception {
        String name = in.getStringExtra("name");
        String ids = in.getStringExtra("id");
        int id = -1;
        if (ids != null && ids.length() > 0) id = parseId(ids);
        int val = in.getIntExtra("val", Integer.MIN_VALUE);

        if ("ping".equals(cmd)) {
            return "pong sdk=" + Build.VERSION.SDK_INT
                    + " model=" + Build.MODEL
                    + " build=" + Build.DISPLAY
                    + " pkg=" + appCtx.getPackageName();
        }
        if ("fields".equals(cmd)) {
            return listFields(in.getStringExtra("prefix"));
        }
        if ("read".equals(cmd)) {
            int fid = id != -1 ? id : resolveAdasField(name);
            int v = doRead(fid);
            return "read " + (name != null ? name : "") + " id=0x" + Integer.toHexString(fid) + " val=" + v;
        }
        if ("write".equals(cmd)) {
            int fid = id != -1 ? id : resolveAdasField(name);
            int r = doWrite(fid, val);
            return "write " + (name != null ? name : "") + " id=0x" + Integer.toHexString(fid)
                    + " val=" + val + " ret=" + r;
        }
        if ("perm".equals(cmd)) {
            return doPerm();
        }
        if ("deviceinfo".equals(cmd)) {
            return deviceInfo();
        }
        return "unknown cmd: " + cmd;
    }

    private static int parseId(String s) {
        s = s.trim();
        if (s.startsWith("0x") || s.startsWith("0X")) return (int) Long.parseLong(s.substring(2), 16);
        if (s.matches(".*[a-fA-F].*")) return (int) Long.parseLong(s, 16);
        return (int) Long.parseLong(s);
    }

    private static int resolveAdasField(String name) throws Exception {
        if (name == null || name.length() == 0) throw new IllegalArgumentException("missing name/id");
        Class<?> c = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds$Adas");
        Field f = c.getField(name);
        return f.getInt(null);
    }

    private String listFields(String prefix) throws Exception {
        StringBuilder sb = new StringBuilder();
        String[] classes = {
                "android.hardware.bydauto.BYDAutoFeatureIds$Adas",
                "android.hardware.bydauto.BYDAutoFeatureIds"
        };
        for (String cn : classes) {
            try {
                Class<?> c = Class.forName(cn);
                Field[] fs = c.getDeclaredFields();
                List<String> lines = new ArrayList<>();
                for (Field f : fs) {
                    if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                    String n = f.getName();
                    if (prefix != null && !n.contains(prefix)) continue;
                    try {
                        int v = f.getInt(null);
                        lines.add(n + "=0x" + Integer.toHexString(v) + "(" + v + ")");
                    } catch (Throwable ignored) {
                    }
                }
                Collections.sort(lines);
                sb.append("[").append(cn).append("] ").append(lines.size()).append("\n");
                for (String s : lines) sb.append(s).append("\n");
            } catch (Throwable t) {
                sb.append("[").append(cn).append("] ERR ").append(t).append("\n");
            }
        }
        return sb.toString();
    }

    private static Object getDevice() throws Exception {
        Class<?> c = Class.forName("android.hardware.bydauto.adas.BYDAutoADASDevice");
        Method gi = c.getMethod("getInstance", Context.class);
        return gi.invoke(null, appCtx);
    }

    private static int doRead(int id) throws Exception {
        Object dev = getDevice();
        Class<?> c = dev.getClass();
        Method g = c.getMethod("get", int[].class, Class.class);
        Object ev = g.invoke(dev, new int[]{id}, Integer.TYPE);
        if (ev == null) return Integer.MIN_VALUE;
        Field iv = ev.getClass().getField("intValue");
        return iv.getInt(ev);
    }

    private static int doWrite(int id, int val) throws Exception {
        Object dev = getDevice();
        Class<?> c = dev.getClass();
        Class<?> evc = Class.forName("android.hardware.bydauto.BYDAutoEventValue");
        Constructor<?> ctor = evc.getDeclaredConstructor();
        ctor.setAccessible(true);
        Object ev = ctor.newInstance();
        Field iv = evc.getField("intValue");
        iv.setInt(ev, val);
        Method set = c.getMethod("set", int[].class, evc);
        Object r = set.invoke(dev, new int[]{id}, ev);
        return (Integer) r;
    }

    private String doPerm() throws Exception {
        Object dev = getDevice();
        Class<?> c = dev.getClass();
        String setP = "", getP = "";
        try {
            setP = String.valueOf(c.getMethod("getSetPermission").invoke(dev));
        } catch (Throwable t) {
            setP = "ERR " + t;
        }
        try {
            getP = String.valueOf(c.getMethod("getGetPermission").invoke(dev));
        } catch (Throwable t) {
            getP = "ERR " + t;
        }
        return "setPerm=" + setP + " getPerm=" + getP;
    }

    private String deviceInfo() throws Exception {
        Object dev = getDevice();
        StringBuilder sb = new StringBuilder();
        sb.append("device=").append(dev).append("\n");
        Method[] ms = dev.getClass().getMethods();
        List<String> names = new ArrayList<>();
        for (Method m : ms) {
            String n = m.getName();
            if (n.startsWith("get") && m.getParameterTypes().length == 0) {
                if (n.equals("getSetPermission") || n.equals("getGetPermission"))
                    continue;
                if (Modifier.isStatic(m.getModifiers())) continue;
                try {
                    Object r = m.invoke(dev);
                    names.add(n + "=" + r);
                } catch (Throwable ignored) {
                }
            }
        }
        Collections.sort(names);
        for (String s : names) sb.append(s).append("\n");
        return sb.toString();
    }
}
