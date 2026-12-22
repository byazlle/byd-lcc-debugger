# byd-lcc-debugger

ADB 广播驱动的车机 ADAS HAL 调试工具。用于通过 ADB 发送指令、在应用进程内反射调用 BYD ADAS HAL 并回传结果。

## 用法

安装 `app-debug.apk` 后：

```bash
# 连通性
adb shell am broadcast -a com.byd.lcc.CMD -p com.byd.lcc.debug --es cmd ping

# 列出 BYDAutoFeatureIds$Adas 的静态常量
adb shell am broadcast -a com.byd.lcc.CMD -p com.byd.lcc.debug --es cmd fields --es prefix ADAS_

# 读取某个 feature 的值
adb shell am broadcast -a com.byd.lcc.CMD -p com.byd.lcc.debug --es cmd read --es name ADAS_ASSIST_DRIVE_MODE_STATUS

# 写入某个 feature 的值
adb shell am broadcast -a com.byd.lcc.CMD -p com.byd.lcc.debug --es cmd write --es name ADAS_ASSIST_DRIVE_MODE_STATUS_SET --ei val 2

# 查 HAL 权限
adb shell am broadcast -a com.byd.lcc.CMD -p com.byd.lcc.debug --es cmd perm

# 结果随时可在 logcat（TAG=LCCDBG）和 /sdcard/Android/data/com.byd.lcc.debug/files/last_result.txt 里看
adb logcat -d -s LCCDBG
```

## 说明

- 传入 `id`（十六进制或十进制）可绕过常量名，直接指定 feature id：
  `--es cmd read --es id 0x32B0E030`
- 该工具通过 `BYDAutoADASDevice.getInstance(ctx)` 反射调用 `set(int[], BYDAutoEventValue)` / `get(int[], Class)`。
- 若目标接口是系统签名权限，普通签名的 APK 可能拿不到权限，命令输出会直接给出失败原因。

## 构建

GitHub Actions 自动构建 debug APK（Artifacts → app-debug）。
