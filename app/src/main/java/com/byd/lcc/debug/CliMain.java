package com.byd.lcc.debug;

import android.content.Context;
import android.os.Build;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * app_process CLI 入口（不依赖安装 APK）：
 *   CLASSPATH=/data/local/tmp/lcccli.dex app_process /system/bin com.byd.lcc.debug.CliMain <cmd> [args]
 * 命令：ping | fields [prefix] | read <name|id> | write <name|id> <val> | perm | info
 */
public class CliMain {
    private static Context ctx;

    public static void main(String[] args) {
        try {
            System.out.println("LCC_CLI_START args=" + java.util.Arrays.toString(args));
            for (String a : args) {
                if (a.equals("ping") || a.equals("perm") || a.equals("info") || a.equals("fields")
                        || a.equals("read") || a.equals("write")) {
                    break;
                }
                if (a.equals("--ctx")) break;
            }
            try {
                Class<?> vmr = Class.forName("dalvik.system.VMRuntime");
                Method getRuntime = vmr.getDeclaredMethod("getRuntime");
                Object rt = getRuntime.invoke(null);
                Method ex = vmr.getDeclaredMethod("setHiddenApiExemptions", String[].class);
                ex.setAccessible(true);
                ex.invoke(rt, (Object) new String[]{"L"});
                System.out.println("hiddenapi_exempt=ok");
            } catch (Throwable t) {
                System.out.println("hiddenapi_exempt=skip(" + t + ")");
            }

            String cmd = args.length > 0 ? args[0] : "ping";
            String a1 = args.length > 1 ? args[1] : null;
            String a2 = args.length > 2 ? args[2] : null;

            if (cmd.equals("ping")) {
                System.out.println("pong sdk=" + Build.VERSION.SDK_INT + " model=" + Build.MODEL + " build=" + Build.DISPLAY);
                ctx = getContext();
                System.out.println("ctx=" + ctx);
                return;
            }

            ctx = getContext();
            System.out.println("ctx=" + ctx);

            switch (cmd) {
                case "fields":
                    System.out.println(listFields(a1));
                    return;
                case "read": {
                    int id = resolveArg(a1);
                    System.out.println("read id=0x" + Integer.toHexString(id) + " -> " + doRead(id));
                    return;
                }
                case "write": {
                    int id = resolveArg(a1);
                    int val = Integer.parseInt(a2);
                    System.out.println("write id=0x" + Integer.toHexString(id) + " val=" + val + " -> " + doWrite(id, val));
                    return;
                }
                case "perm": {
                    Object dev = getDevice();
                    System.out.println("dev=" + dev);
                    if (dev != null) {
                        try {
                            System.out.println("setPerm=" + dev.getClass().getMethod("getSetPermission").invoke(dev));
                        } catch (Throwable t) { System.out.println("setPerm ERR " + t); }
                        try {
                            System.out.println("getPerm=" + dev.getClass().getMethod("getGetPermission").invoke(dev));
                        } catch (Throwable t) { System.out.println("getPerm ERR " + t); }
                    }
                    return;
                }
                case "info":
                    System.out.println(info());
                    return;
                default:
                    System.out.println("unknown cmd " + cmd);
            }
        } catch (Throwable t) {
            System.out.println("LCC_CLI_ERR " + t);
            t.printStackTrace(System.out);
        }
    }

    private static Context getContext() {
        try {
            Class<?> looper = Class.forName("android.os.Looper");
            looper.getMethod("prepareMainLooper").invoke(null);
            System.out.println("looper_prepare=ok");
        } catch (Throwable t) {
            System.out.println("looper_prepare_err=" + t);
        }
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method m = at.getDeclaredMethod("systemMain");
            m.setAccessible(true);
            Object thread = m.invoke(null);
            Method gsc = at.getDeclaredMethod("getSystemContext");
            gsc.setAccessible(true);
            Object c = gsc.invoke(thread);
            if (c != null) return (Context) c;
        } catch (Throwable t) {
            System.out.println("ctx_systemMain_err=" + t + " cause=" + t.getCause());
        }
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method m = at.getDeclaredMethod("currentActivityThread");
            m.setAccessible(true);
            Object thread = m.invoke(null);
            if (thread != null) {
                Method gsc = at.getDeclaredMethod("getSystemContext");
                gsc.setAccessible(true);
                return (Context) gsc.invoke(thread);
            }
        } catch (Throwable t) {
            System.out.println("ctx_current_err=" + t);
        }
        return null;
    }

    private static int resolveArg(String s) throws Exception {
        if (s == null) throw new IllegalArgumentException("missing arg");
        String t = s.trim();
        try {
            if (t.startsWith("0x") || t.startsWith("0X")) return (int) Long.parseLong(t.substring(2), 16);
            if (t.matches("[0-9]+")) return Integer.parseInt(t);
        } catch (Exception ignored) {
        }
        Class<?> c = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds$Adas");
        Field f = c.getField(t);
        return f.getInt(null);
    }

    private static Object getDevice() throws Exception {
        Class<?> c = Class.forName("android.hardware.bydauto.adas.BYDAutoADASDevice");
        Method gi = c.getMethod("getInstance", Context.class);
        return gi.invoke(null, ctx);
    }

    private static int doRead(int id) throws Exception {
        Object dev = getDevice();
        Method g = dev.getClass().getMethod("get", int[].class, Class.class);
        Object ev = g.invoke(dev, new int[]{id}, Integer.TYPE);
        if (ev == null) return Integer.MIN_VALUE;
        Field iv = ev.getClass().getField("intValue");
        return iv.getInt(ev);
    }

    private static int doWrite(int id, int val) throws Exception {
        Object dev = getDevice();
        Class<?> evc = Class.forName("android.hardware.bydauto.BYDAutoEventValue");
        Constructor<?> ctor = evc.getDeclaredConstructor();
        ctor.setAccessible(true);
        Object ev = ctor.newInstance();
        Field iv = evc.getField("intValue");
        iv.setInt(ev, val);
        Method set = dev.getClass().getMethod("set", int[].class, evc);
        Object r = set.invoke(dev, new int[]{id}, ev);
        return (Integer) r;
    }

    private static String listFields(String prefix) throws Exception {
        StringBuilder sb = new StringBuilder();
        String[] classes = {
                "android.hardware.bydauto.BYDAutoFeatureIds$Adas",
                "android.hardware.bydauto.BYDAutoFeatureIds"
        };
        for (String cn : classes) {
            try {
                Class<?> c = Class.forName(cn);
                List<String> lines = new ArrayList<>();
                for (Field f : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                    String n = f.getName();
                    if (prefix != null && !n.contains(prefix)) continue;
                    try {
                        int v = f.getInt(null);
                        lines.add(n + "=0x" + Integer.toHexString(v) + "(" + v + ")");
                    } catch (Throwable ignored) {}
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

    private static String info() throws Exception {
        Object dev = getDevice();
        StringBuilder sb = new StringBuilder();
        sb.append("device=").append(dev).append("\n");
        if (dev == null) return sb.toString();
        List<String> names = new ArrayList<>();
        for (Method m : dev.getClass().getMethods()) {
            String n = m.getName();
            if (!n.startsWith("get") || m.getParameterTypes().length != 0) continue;
            if (Modifier.isStatic(m.getModifiers())) continue;
            if (n.equals("getSetPermission") || n.equals("getGetPermission")) continue;
            try {
                names.add(n + "=" + m.invoke(dev));
            } catch (Throwable ignored) {}
        }
        Collections.sort(names);
        for (String s : names) sb.append(s).append("\n");
        return sb.toString();
    }
}
