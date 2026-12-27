# Muse VivoHealth Bridge

把 vivo 手表的睡眠、心率、步数数据同步到你自己的服务器 / AI 助手。

当前状态（2026-12-28）：App 已更名 **Muse Health Bridge**，最新
已装 v0.3.2（v0.3.3 运动记录待批量发布）；每小时自动同步、整夜睡眠缓存、15 分钟心率采样攒全天曲线
均已真机验证；MCP 服务器三工具带 MCP Apps 界面卡片，已在
MCPJam Inspector 实测。机型兼容情况见
[COMPATIBILITY.md](COMPATIBILITY.md)，欢迎用 issue 模板反馈你的
机型组合（勿贴个人信息与健康数据）。v0.3.2 发布说明草稿见
[RELEASE-NOTES-v0.3.2.md](RELEASE-NOTES-v0.3.2.md)。
其他品牌（小米/华为/三星）路线调研见
[docs/OTHER-BRANDS.md](docs/OTHER-BRANDS.md)，路线图见
[ROADMAP.md](ROADMAP.md)。

国内版 vivo健康不写入 Google Health Connect，官方 Health Kit 也不对个人开发者开放。这个项目走手机本地路线：一个只读的 Android 小 App 读取 vivo健康在手机本地的私有接口，经你自己的 Cloudflare Worker 中转，把数据送到你手里。全程不解绑、不重置、不刷手表。

## 架构

```
vivo 手表 ──蓝牙──> vivo健康（手机）
                        │ 本地私有接口（只读，一次 ADB 授权）
                        ▼
                  Muse 健康桥 App（本仓库 android/）
                        │ HTTPS，每小时上传，失败本地排队重试
                        ▼
                  Cloudflare Worker + D1（本仓库 relay/，你自己的免费账号）
                        │ 拉取并确认删除
                        ▼
                  你的服务器 / AI 助手
```

能读到的数据：

- 昨晚睡眠：入睡/醒来时间、总时长、深睡/浅睡/REM/清醒分段、睡眠评分
- 最新体征：心率、血氧、压力（取决于手表是否开启对应监测）
- 今日活动：步数、距离、卡路里
- 最新运动记录（v0.3.3 起，原始类型/数值码，语义未公开不标注）

已验证环境：vivo X100s（OriginOS 7 / Android 17）+ vivo Watch GT 一代。其他机型未验证，接口是 vivo 私有接口，厂商随时可能改动。兼容矩阵与反馈方式见 [COMPATIBILITY.md](COMPATIBILITY.md)。

## 快速开始

### 1. 构建并安装 App

需要 JDK 17 和 Android SDK（platform 35 + build-tools 35）。无 Gradle、无第三方依赖，纯框架 API：

```bash
cd android
JAVA_HOME=/path/to/jdk ANDROID_HOME=/path/to/android-sdk ./build.sh
adb install muse-vivohealth.apk
```

也可以用 Android Studio 打开源码自行构建。注意：签名密钥一旦更换，等于新 App，授权和已存令牌都会清掉。

### 2. 一次 ADB 授权

睡眠/心率接口需要 `com.vivo.health.widget.permission`，正常安装系统不会给，用自己的电脑授权一次（可随时撤销）：

```bash
adb shell pm grant dev.muse.vivohealth com.vivo.health.widget.permission
adb shell dumpsys package dev.muse.vivohealth | grep vivo.health.widget
# 看到 granted=true 即成功；打开 App 应显示 GRANTED 并能读到昨晚睡眠
```

完整说明和撤销方法见 [docs/ADB-GRANT.md](docs/ADB-GRANT.md)。授权完记得关掉手机的 USB 调试。

### 3. 部署中转（Cloudflare 免费档）

```bash
cd relay
npm i -g wrangler
wrangler login
wrangler d1 create muse-vivohealth        # 把返回的 database_id 填进 wrangler.toml
wrangler d1 execute muse-vivohealth --remote --file schema.sql
wrangler secret put INGEST_TOKEN          # 自己生成一个强随机串，手机上传用
wrangler secret put ADMIN_TOKEN           # 另一个强随机串，拉取用
wrangler deploy
```

部署后得到 `https://muse-vivohealth-relay.<你的子域>.workers.dev`。免费档额度（每天 10 万次 Worker 请求）对每小时一次的上传绰绰有余。

### 4. 配对

App 里填中转地址。两种方式二选一：

- **配对码**：往 D1 的 `pairing` 表写入一个 6 位码的 SHA-256 哈希和过期时间（15 分钟），App 里输入该码，点「配对」，令牌自动保存。码单次有效，错 5 次失效。
- **手动令牌**：直接把 `INGEST_TOKEN` 填进 App 的令牌框。

然后点「立即读取并上传」验证。之后 App 每小时在后台自动读取上传，网络失败时批次在本地排队，下次补传，不丢数据。

### 5. 拉取数据

```bash
RELAY_URL=https://muse-vivohealth-relay.<你的子域>.workers.dev \
RELAY_ADMIN_TOKEN=<ADMIN_TOKEN> \
node relay/drain.mjs
```

批次会追加写入本地 JSONL，确认落盘后才删除中转里的副本。也可以直接用 Cloudflare D1 API 查询 `batches` 表。

## 接口

中转 Worker 的接口：

- `POST /pair` — 6 位配对码换取上传令牌（单次、限时、限尝试次数）
- `POST /v1/health/batches`（Bearer INGEST_TOKEN）— 手机上传，`batch_id` 幂等
- `GET /v1/relay/pending?limit=200`（Bearer ADMIN_TOKEN）— 拉取待处理批次
- `POST /v1/relay/drained`（Bearer ADMIN_TOKEN）— 确认已存，删除缓冲行
- `GET /v1/relay/status`（Bearer ADMIN_TOKEN）— 待拉取数量
- `GET /healthz` — 存活检查

## 安全说明

- App 只申请 6 个权限：联网、网络状态、开机自启、闹钟唤醒、vivo健康读权限、步数读权限。没有蓝牙、定位、传感器、通知权限。
- 所有读取都是只读的，不写 vivo健康、不碰手表配对/支付/eSIM。
- 上传令牌存在手机 Keystore 加密存储里；中转里暂存的是明文健康 JSON（TLS 传输），拉走即删。令牌请当密码保管，可随时轮换：重新部署中转会换新令牌，手机重新配对即可。
- ADB 授权随时可撤销（`pm revoke` 或卸载 App），撤销后睡眠/心率立即读不到。
- 健康数据很敏感。中转请部署在你自己的账号下，不要把令牌提交进仓库或发到聊天里。

## 已知限制

- 不是实时的：手表隔一阵才同步到手机，App 每小时上传一次。看睡眠和全天活动足够，看实时心率不行。
- 后台唤醒：v0.1.x 靠 JobScheduler，在 vivo OriginOS 上会被待机配额无限期推迟（白名单也救不了）；v0.2.0 起改用闹钟唤醒，需在系统设置里给 App 开「闹钟和提醒」权限。详见 [CHANGELOG.md](CHANGELOG.md)。
- 睡眠接口只返回最新一条：白天午睡后昨晚整夜记录会被顶掉。v0.3.0 起 App 缓存整夜记录，最新为午睡时批次附带可选字段 `cached_night_sleep`（含 `cached_at_ms`）；前提是午睡前至少同步过一次整夜记录。
- 心率接口只返回最新单值，无历史序列（v0.3.1 探针真机确认）。v0.3.2 起 App 每 15 分钟本地采样一次最新心率（按源时间戳去重、保留 48 小时），每小时批次附带可选字段 `heart_history`（`[{ts_ms, bpm}]`，近 24 小时全部采样点）；手表没产生新读数时采样点会稀疏，曲线粒度以手表同步节奏为准。
- 血氧/压力取决于手表监测开关，没开的话只有旧记录。
- `workers.dev` 域名在部分网络下会被拦，手机需要能正常访问它（例如代理规则放行）；访问不了时数据排队等待，不会丢。
- vivo 私有接口无官方文档，系统升级后可能失效；App 对读不到的数据会明确报状态，不会编造数值。
- 本项目与 vivo 无关，使用私有接口的风险自负。

## 致谢

vivo健康本地接口的存在和形状，最早由 [akari-pulse](https://github.com/yoruuuchan/akari-pulse) 项目公开记录，本仓库的 App 和中转是独立实现的，接口形状参考了该项目的研究成果。

## License

[MIT](LICENSE)
