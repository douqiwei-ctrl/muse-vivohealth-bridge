# ADB 一次授权说明

> ⚠️ 请在理解每一步的前提下操作，授权只用你自己的电脑。
> 全程不解绑、不重置手表，不改 vivo健康 本身。

## 这一步在做什么

App 要读 vivo健康在手机本地的睡眠/心率接口，这个权限
（`com.vivo.health.widget.permission`）正常安装时系统不会给，
需要你用自己的电脑通过 ADB 亲手授权一次。只授权这一个权限、
只给这一个 App，随时可撤销。授权后 App 界面会显示 `GRANTED`。

注意：重装 App 会清掉授权，需要重跑一次；系统大版本升级后也可能要重验。
已在 vivo X100s（OriginOS 7 / Android 17）上验证成功。其他机型/系统版本上
如果系统拒绝，命令会报错、App 显示 `NOT_GRANTED`，没有任何副作用，
请先确认权限名是否被厂商改动。

## 准备

- 电脑（Windows/Mac/Linux 均可）+ 数据线
- 电脑装 Android platform-tools（adb）：https://developer.android.com/tools/releases/platform-tools
- 手机：设置 → 开发者选项 → 打开「USB 调试」
  （开发者选项入口：设置 → 系统管理 → 关于手机 → 连点「软件版本号」7 次）

## 授权（电脑终端执行）

```bash
adb devices            # 手机上点「允许 USB 调试」后应显示 device
adb shell pm grant dev.muse.vivohealth com.vivo.health.widget.permission
```

验证是否真的授上（有的系统命令不报错但实际没给，以这条回读为准）：

```bash
adb shell dumpsys package dev.muse.vivohealth | grep -A2 -B2 vivo.health.widget
# 看到 granted=true 即成功；然后打开 App，状态应显示 GRANTED 并能读到昨晚睡眠
```

## 撤销（随时）

```bash
adb shell pm revoke dev.muse.vivohealth com.vivo.health.widget.permission
```

撤销后 App 显示 `NOT_GRANTED`，睡眠/心率立即读不到。卸载 App 也等于全部撤销。

## 收尾

- 用完把手机「USB 调试」关掉（开发者选项里），不要授权不认识的电脑。
- 授权期间电脑能访问手机，务必用自己的电脑。
