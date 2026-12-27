# Muse Health Bridge v0.3.2（Release 草稿）

> 状态：草稿。当前自动化通道只有读取 Release 的能力，没有创建 Release /
> 上传资产的工具，无法自动发布。待仓库维护者有空时，按本文在 GitHub
> 网页创建 tag `v0.3.2` 的 Release，并上传 APK 资产
> `muse-vivohealth-v032.apk`（干净文件名，无多余点号）。

把 vivo 手表的睡眠、心率、步数同步到你自己的服务器 / AI 助手。
手机本地只读读取 vivo健康私有接口，经你自己的 Cloudflare Worker
中转送出。全程不解绑、不重置、不刷手表。

## 本版功能

- App 更名 **Muse Health Bridge**（包名 `dev.muse.vivohealth` 不变）。
- 心率采样曲线：vivo健康接口只有最新心率单值、无历史序列
  （v0.3.1 探针真机确认），v0.3.2 起 App 每 15 分钟本地采样
  一次最新心率（按源时间戳去重、保留 48 小时），每小时上传
  批次附带近 24 小时全部采样点 `heart_history`，服务端可拼
  全天曲线。采样只读本地、无网络，耗电可忽略。
- 整夜睡眠缓存（v0.3.0）：午睡顶掉整夜记录时，批次附带
  `cached_night_sleep`。
- 每小时闹钟唤醒后台同步（v0.2.0），本地排队、失败补传。
- MCP 服务器三工具（睡眠/活动/体征）带 MCP Apps 界面卡片，
  已在 MCPJam Inspector 真机测试；体征工具含近 24 小时
  心率曲线摘要（点数/最低/最高/平均）。
- 兼容矩阵与反馈模板：见 [COMPATIBILITY.md](COMPATIBILITY.md)。

## 安装

1. 下载 `muse-vivohealth-v032.apk` 安装（侧载，需允许未知来源）。
2. 打开一次 App，在系统设置里给它开「闹钟和提醒」权限
   （后台每小时同步靠闹钟唤醒）。
3. 部署你自己的 Cloudflare 中转并配对：见 README「快速开始」。

## ADB 授权（必需，一次）

睡眠/心率接口需要电脑授权一次（可随时撤销）：

```bash
adb shell pm grant dev.muse.vivohealth com.vivo.health.widget.permission
```

打开 App 显示 GRANTED 即成功。完整说明见
[docs/ADB-GRANT.md](docs/ADB-GRANT.md)。授权完关掉 USB 调试。

**注意：覆盖升级 App 后授权会被系统重置**，需重新执行上面命令
一次（令牌和设置保留，步数不受影响）。

## 已知限制

- 心率曲线是 15 分钟采样攒的，不是手表原始曲线；手表到手机
  同步不勤时采样点会稀疏、有断档，看趋势够、精细分析不够。
- 血氧/压力取决于手表监测开关；未开启时只有旧记录，本项目
  不处理、不汇报旧值。
- 睡眠接口只返回最新一条；整夜缓存的前提是午睡前至少同步
  过一次整夜记录。
- 不是实时的：手表隔一阵才同步到手机，App 每小时上传。
- 已验证环境仅 vivo X100s（OriginOS 7 / Android 17）+
  vivo Watch GT（一代）；其他机型见兼容矩阵，欢迎反馈
  （勿贴个人信息与健康数据）。
- vivo 私有接口无官方文档，系统升级后可能失效；读不到时
  App 明确报状态，不编造数值。
