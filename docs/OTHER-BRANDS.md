# 其他安卓品牌路线调研（层 2）

> 调研日期：2026-12-28。只看公开资料，未克隆/运行任何第三方代码，
> 未在真机验证。结论分「有公开证据」与「不确定」两档，动手前
> 必须有对应品牌真机验证（项目原则）。

## 总判断

和 vivo 不同，小米、三星的官方 App 在海外版都已写入
**Health Connect**（Android 系统级健康数据总线，Android 14+
内置，含睡眠/心率/步数/运动等类型 [1]）。所以层 2 的第一选择
不是每家逆向私有 provider，而是**桥 App 增加一个 Health
Connect 读取模块**：用户在厂商 App 里开 Health Connect 同步、
在系统里授权桥 App 读取，桥 App 照旧每小时上传。一次实现覆盖
所有写入 Health Connect 的品牌，权限走系统正规流程，不需要
ADB 授权。代价：Health Connect 读取通常要求 App 在前台或
持有后台读取权限（需单独申请/授权），且只能读到厂商愿意写
进来的类型，厂商专有评分（如睡眠评分）一般拿不到。

华为是例外且证据冲突，见下。

## 小米（小米运动健康 / Mi Fitness）

- **Health Connect**：有公开证据支持。Google Play 版小米运动
  健康的权限说明里明确列了 Health Connect（健康互联）权限，
  用于把运动健康数据同步至 Google Health Connect [2]；多家
  第三方指南描述的路径一致：Mi Fitness → 我的 → 第三方数据 →
  Health Connect，授权写入步数/心率/睡眠/运动等，且需先开
  云同步 [3][4]。老设备走 Zepp Life 的不写 Health Connect
  [4]（指南说法，未真机验证）。
- **国内版不确定**：国内应用商店版是否带同一入口、国内 ROM
  是否有可用的 Health Connect，未找到权威说明。另有非官方
  项目走小米云接口拉数据再写 Health Connect [5]，说明至少
  部分国内用户没有直连入口——但这也可能是地区/版本差异，
  不能据此断言。**验证需求**：国内小米手机 + 手环真机，
  查第三方数据页有无 Health Connect、写入后系统里有无记录。
- **本地 provider 可能性**：未找到公开的本地 ContentProvider
  文档；不建议逆向，Health Connect 路线优先。
- **风险**：云同步前置意味着数据先上小米云（用户自己的账号，
  需在文档里明示）；写入类型随版本变化；后台同步受省电策略
  影响（指南普遍提醒关电池优化 [3]）。

## 华为（华为运动健康）

- **Health Connect：证据冲突，按地区/版本而定。**
  - 多家海外指南（2026 年更新）称华为运动健康**不直接写**
    Health Connect，需第三方 Health Sync 经华为云授权中转
    [6][7][8]。
  - 但有国内用户 2026-10 的实测记录：在 vivo 手机上装华为
    运动健康，开 Health Kit 授权后数据直接进手机本地
    Health Connect（步数/心率/睡眠/血氧），自建 App 读取
    推送 [9]；另一篇同作者记录路径为「我的 → 隐私管理 →
    数据共享与授权 → 打开 Health Kit」[10]。
  - 还有资料提到华为香港服务 2026-09 隐私声明描述了经授权
    向 Health Connect 共享健身与睡眠数据 [11]。
  - 合理解释：新版本/部分地区已支持直写，海外旧指南未跟上；
    或入口名称与可用性随账号地区、App 版本、手机品牌变化。
    **不能断言普遍可用。**
- **本地 provider 可能性**：未找到公开文档；官方出口据用户
  记录只有轨迹导出与隐私中心数据副本 [9]，不适合日常同步。
- **风险**：华为手机（无 Google 服务）上 Health Connect
  本身可能不可用；账号地区决定共享入口；走 Health Sync
  中转则多一个付费第三方与云授权，不符合本项目「只经用户
  自己中转」原则，只能作为用户自选方案在文档中提及。
- **验证需求**：华为手表 + 非华为安卓手机真机，按 [9][10]
  路径查 Health Kit 入口与 Health Connect 实际记录；
  再试华为手机本体。

## 三星（Samsung Health）

- **Health Connect**：官方支持，证据最强。三星开发者博客
  明说 Samsung Health 自 6.22.5（2022-10）起与 Health
  Connect 双向同步，并给出类型映射表：步数、运动（含卡路里/
  距离/心率）、心率、睡眠及分期、血氧、体重等 [12]；同步
  范围随 Samsung Health 版本变化，活动追踪器数据不同步
  [12]。Health Connect 读取有前台限制的说明也在该文 [12]。
- **本地 SDK**：Samsung Health Data SDK 可直读 Samsung
  Health 数据（含睡眠评分等 Health Connect 没有的项），
  开发者模式免伙伴申请即可读，但**分发 App 需提交伙伴申请
  并获批**，写入另需授权码 [13][14]。对开源自用项目，
  Health Connect 路线无审批门槛，优先；SDK 只在需要专有
  评分时考虑，且审批结果不确定。
- **风险**：国行三星的 Samsung Health / Health Connect
  可用性未查到权威说明，需真机验证；同步触发时机（手表
  同步到手机后才写）影响时效。

## 建议顺序

1. **Health Connect 读取模块**（覆盖小米海外版、三星、以及
   华为若直写成立）：先做权限与后台读取可行性验证，再接
   现有批次格式（睡眠/心率/步数/运动归一）。
2. 华为真机验证直写是否成立，成立则自动被第 1 步覆盖。
3. 小米国内版真机验证；若无直连入口，再评估其他路线
   （云接口涉及账号登录与非官方接口，风险高，默认不做）。

## 来源

[1] Google 支持：Health Connect 数据类型
    https://support.google.com/android/answer/13770320?hl=en-GB
[2] Google Play 小米运动健康权限说明
    https://play.google.com/store/apps/details?id=com.xiaomi.wearable&hl=zh
[3] Xiaomi steps missing in Health Connect? (tadapp.eu)
    https://tadapp.eu/en/blog/xiaomi-steps-health-connect
[4] NestEgg 支持：Xiaomi on Android
    https://support.nestegghealth.com/articles/wearables/android-xiaomi
[5] 非官方项目 Xiaomi Health Connect Bridge（仅作存在性参考，
    未审计、未运行其代码）
    https://github.com/OhiyoX/xiaomi-health-connect-bridge
[6] GoVida：How to connect Huawei Health to Health Connect
    https://govida.io/faqs/how-to-connect-huawei-health-to-health-connect/
[7] Propulsion：Huawei watch compatibility
    https://propulsionhealth.com/en/help/article/huawei-health-with-propulsion
[8] Sahha：Huawei Health API Alternative
    https://sahha.ai/integrations/huawei-health/
[9] 国内用户实测：华为运动健康数据推回家（2026-10）
    https://blog.devlabs.cc/2026/10/10/2026-10-10-huawei-health-webhook-pipeline/
[10] 同作者：提取华为运动健康数据到当日日记（2026-09）
    https://blog.devlabs.cc/2026/09/06/2026-09-06-huawei-health-daily-note/
[11] Huawei Health sync guide（faceoff.watch，2026-12-12 更新）
    https://faceoff.watch/articles/link-huawei-health-with-other-fitness-apps
[12] Samsung Developer：Accessing Samsung Health Data through
    Health Connect
    https://developer.samsung.com/health/blog/en/accessing-samsung-health-data-through-health-connect
[13] Samsung Developer：Migration Guide to Samsung Health Data SDK
    https://developer.samsung.com/health/data/migration-guide/overview.html
[14] Sahha：Samsung Health Data SDK vs Health Connect
    https://sahha.ai/blog/samsung-health-data-sdk-vs-health-connect/
