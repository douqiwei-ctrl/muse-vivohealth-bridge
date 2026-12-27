# Changelog

## Unreleased (2026-12-28)

- MCP 心率卡片画近 24 小时曲线：`get_latest_vitals` 的
  `heart_curve_24h` 新增 `points` 数组，vitals 卡片用纯
  SVG 折线渲染（无外部依赖）；无数据不画、只有 1 个点时
  文字提示。合成数据 stdio 自测通过。
- 新增 docs/OTHER-BRANDS.md：小米/华为/三星层 2 路线调研
  （Health Connect 优先、华为证据冲突、均需真机验证）。
- App v0.3.3（未发布，等批量版本一起装）：批次新增可选
  `latest_exercise`，读 MYSELF_DATA 的 exercise* 字段
  （探针确认键名）；类型/数值/单位码语义未公开，原始码
  直传不标注含义，过期（>24 小时）标注不隐藏，读不到
  明确 NO_DATA。无新增权限，包名/签名不变。

## Unreleased (2026-12-27)

- 新增兼容矩阵 COMPATIBILITY.md（已验证组合 + 待验证模板）与
  GitHub issue 模板 `.github/ISSUE_TEMPLATE/compatibility.yml`
  收集机型反馈，明确提醒勿贴个人信息/健康数据。
- 新增 RELEASE-NOTES-v0.3.2.md 发布说明草稿（功能/安装/ADB
  授权/已知限制）；自动化通道无创建 Release/上传资产工具，
  待维护者网页发布并上传 APK。
- README 更新当前状态（更名 Muse Health Bridge、MCP 卡片、
  心率采样曲线）并链接兼容矩阵。

## App v0.3.2 (2026-12-26)

- 心率曲线退路方案：探针确认 vivo健康 provider 无心率历史
  （MYSELF_DATA 无数组键、候选路径全无应答），改为桥 App
  本地采样攒曲线。新增独立的 15 分钟采样闹钟
  （HeartSampleAlarm，与每小时上传闹钟分开的请求码/接收器，
  只读最新心率、不上传、不动每小时同步与下次同步显示；
  开机与打开 App 时一并挂载）。采样按源时间戳去重存入
  App 私有历史（保留 48 小时），每小时批次新增可选字段
  `heart_history`（`[{ts_ms, bpm}]`，近 24 小时全部采样点，
  最旧在前），即每次上传都包含之前全部曲线；采样失败静默
  跳过、不编造点。批次当前心率也并入采样。
- 耗电：15 分钟一次极短读取（单次 provider 查询 + 小文件
  重写，无网络），96 次/天，相对于每小时上传的网络射频
  开销可忽略。
- 移除 v0.3.1 的 `diagnostics` 探针字段（使命完成，减小批次）。
- MCP `get_latest_vitals` 新增近 24 小时心率曲线摘要
  （采样点数、最低/最高/平均，跨批次按时间戳去重合并），
  文字与 structuredContent（`heart_curve_24h`）都有；
  卡片暂不画曲线。
- 无新增权限（仍 6 项），包名/签名/label 不变。

## App v0.3.1 (2026-12-26)

- App 改名为纯英文 "Muse Health Bridge"（包名不变）。
- 心率历史曲线探针：公开资料与已知 provider 形状里只有最新
  心率单值（care/healthCare 的 MYSELF_DATA），未找到可信的历史
  序列接口。批次新增可选 `diagnostics` 字段，只报 provider
  形状（列名、行数、MYSELF_DATA 键名与值类型/数组长度、几个
  候选路径是否应答），不含任何健康数值；真机一批即可判断
  历史序列藏在哪里。现有字段与权限不变。

- 修复卡片高度上报：量卡片真实高度而非 scrollHeight（iframe 初始高时缩不下来留白）。
## MCP v1.1.0 (2026-12-26)

- MCPJam Inspector 真机测试通过：三工具可识别、深色睡眠卡正常
  弹出（标题/时长/评分/分段比例条正常，无 CSP 报错）。
- 修复真机发现的小瑕疵：卡片页 html/body 背景由透明改纯黑
  （透明底在沙箱 iframe 里被宿主白底衬出），并按 MCP Apps
  规范在内容尺寸变化时发 `ui/notifications/size-changed`
  （ResizeObserver + 渲染后上报 width/height），宿主可据此
  自适应 iframe 高度，减少卡片下方留白。

- 三个工具都加 MCP Apps（SEP-1865）界面卡片：`_meta.ui.resourceUri`
  指向 `ui://vivohealth/{sleep,activity,vitals}.html` 单文件 HTML
  （`text/html;profile=mcp-app`，仿 Apple 健康深色卡片，睡眠含
  深/浅/REM/清醒分段比例条），结果附 `structuredContent`；
  文字返回原样保留，不支持 UI 的宿主自动退回文字。
- 依赖：新增 `@modelcontextprotocol/ext-apps ^1.7.5`（1.x 线兼容
  MCP SDK 1.x 与 zod 3，react 为可选 peer、不安装）；SDK 升到
  `^1.29.0`、zod `^3.25.0`；Node 要求由 >=18 升到 >=20
  （ext-apps 的 engines 要求）。
- 睡眠工具优先整夜记录：`cached_night_sleep` 与 `sleep` 一起
  按整夜（>=3 小时）优先、再按醒来时间选，午睡不再盖过整夜。

## App v0.3.0 (2026-12-22)

- 整夜睡眠缓存：读到整夜记录（夜间睡眠 >= 3 小时）时存入本地；
  之后最新记录变成午睡/短睡时，批次附带可选字段
  `cached_night_sleep`（原睡眠 JSON + `cached_at_ms`），
  解决午睡顶掉昨晚整夜记录的问题。睡眠卡优先显示整夜记录，
  显示缓存时标注缓存时间与最新午睡时长。
- 本地历史与步数图：每次同步把 {ts, steps, heart} 追加到
  本地历史文件（滚动保留约 500 条，不上传）；活动卡新增
  近 24 小时每小时步数增量柱状图，无历史时显示占位文案。
- 同步卡显示下一次闹钟预计时间。
- 无新增权限，配对/令牌/上传协议不变（仅新增可选字段）。

## App v0.2.4 (2026-12-21)

- 图标叶子重绘：尖卵形叶面 + 弧形叶脉。

## App v0.2.3 (2026-12-21)

- 新图标：深色圆角底 + 绿色渐变心电脉冲 + 小叶子，
  `android/make_icon.py` 程序化生成各密度 PNG（构建前先运行它生成 `res/mipmap-*/ic_launcher.png`）。

## App v0.2.2 (2026-12-21)

- 界面改版：仿 Apple 健康的卡片式布局——纯黑底、
  睡眠/心率/活动/同步四张圆角卡片、彩色分区标题、
  大号数值。

## App v0.2.1 (2026-12-21)

- 界面美化：深色主题、状态卡片、睡眠分段比例条
  （深睡/浅睡/REM/清醒）、圆角按钮与输入框。
  纯框架 View 实现，无第三方依赖。

## App v0.2.0 (2026-12-21)

### 修复：后台不自动同步（vivo OriginOS）

问题现象（vivo X100s / OriginOS 7 / Android 17 实测）：

- 手动点「立即读取并上传」一切正常，睡眠/心率/步数完整到达。
- 但后台每小时同步从不自动发生：连续多晚没有自动批次，
  打开 App 时待上传队列为 0——不是传不上去，是后台任务
  根本没被唤醒读数据。
- 自启动白名单、后台耗电管理「允许后台耗电」都已打开，
  依然不醒。

原因判断：App 靠 JobScheduler 周期任务唤醒。侧载且很少打开的
App 会被系统归入低频待机档，周期任务配额被无限期推迟；
自启动/耗电白名单管的是进程拉起，管不了 JobScheduler 配额。

修复：新增 AlarmManager 每小时闹钟唤醒（链式单次闹钟，
`setExactAndAllowWhileIdle`，未授权精确闹钟时退化为
`setAndAllowWhileIdle`），JobScheduler 保留作备份通道。
开机和打开 App 时都会重新挂载。需要用户在系统设置里给
App 开「闹钟和提醒」特殊权限（一次性）。

验证状态：已修复并真机验证（2026-12-23 起每小时自动批次
持续到达；2026-12-26 补授权后睡眠/心率完整同步）。

注意（同日实测）：覆盖升级后 ADB 授权的
`com.vivo.health.widget.permission` 被系统重置为
NOT_GRANTED（令牌和设置保留，步数仍可读，睡眠/心率
读不到），需要用电脑重新执行一次 `pm grant`。

### 已知问题：午睡会顶掉昨晚睡眠

vivo健康睡眠接口只返回最新一条睡眠记录。白天午睡后，
接口返回午睡记录，昨晚整夜睡眠就读不到了——如果早上
没来得及同步，昨晚数据会丢。缓解办法：早上起床后尽快
同步一次（后台自动同步修好后由每小时任务覆盖）；
v0.3.0 起 App 侧缓存整夜记录并随批次附带 `cached_night_sleep`。

## App v0.1.1 (2026-12-15)

- 新增配对码 UI：填中转地址 + 6 位配对码即可配对，
  令牌存入 Keystore。

## App v0.1.0 (2026-12-14)

- 首版：只读 vivo健康本地接口（睡眠分段/评分、心率/血氧/
  压力、步数/距离/卡路里），本地排队、HTTPS 上传、
  JobScheduler 每小时后台同步。
