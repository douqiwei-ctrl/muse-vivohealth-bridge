# muse-vivohealth-bridge MCP Server

基于 Node.js（`stdio` 传输）的 Model Context Protocol (MCP) 服务端，用于读取 `muse-vivohealth-bridge` 生成的 JSONL 健康数据文件（默认 `./batches.jsonl`），向 AI 助手提供手表睡眠、今日活动与体征查询工具。

## 环境要求

- Node.js >= 18.0.0

## 安装

在仓库根目录下进入 `mcp` 目录并安装依赖：

```bash
cd mcp
npm install
```

## 环境变量

| 变量名 | 必填 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `HEALTH_STORE` | 否 | `./batches.jsonl` | JSONL 数据文件路径。由桌面端 MCP 客户端拉起时工作目录可能不是仓库目录，建议配置为**绝对路径**。 |

## 客户端配置示例

### 1. Claude Desktop

编辑 Claude Desktop 配置文件：
- **macOS**: `~/Library/Application Support/Claude/claude_desktop_config.json`
- **Windows**: `%APPDATA%\Claude\claude_desktop_config.json`

```json
{
  "mcpServers": {
    "vivohealth": {
      "command": "node",
      "args": ["/path/to/muse-vivohealth-bridge/mcp/index.js"],
      "env": {
        "HEALTH_STORE": "/path/to/muse-vivohealth-bridge/batches.jsonl"
      }
    }
  }
}
```

### 2. 通用 MCP 客户端（Cursor / Windsurf / Cline 等）

在支持 `stdio` 协议的 MCP 客户端配置中添加如下条目（将 `/path/to/...` 替换为本机实际路径）：

```json
{
  "mcpServers": {
    "vivohealth": {
      "type": "stdio",
      "command": "node",
      "args": ["/path/to/muse-vivohealth-bridge/mcp/index.js"],
      "env": {
        "HEALTH_STORE": "/path/to/muse-vivohealth-bridge/batches.jsonl"
      }
    }
  }
}
```

## 提供工具说明

| 工具名称 | 参数 | 功能说明 |
| :--- | :--- | :--- |
| `get_latest_sleep` | 无 | 读取最新一晚 `status === "PASS"` 的睡眠记录，将毫秒时长换算为小时，展示批次所属本地时区的入睡/醒来时间与睡眠评分。若数据缺失或状态非 `PASS`，明确提示无有效数据。 |
| `get_today_activity` | 无 | 读取最新批次的 `today_activity`，返回步数、距离（米/公里）、卡路里消耗，并注明该批次数据的本地同步时间。 |
| `get_latest_vitals` | 无 | 分别检索心率（`heart_rate`）、血氧（`spo2`）和压力（`stress`）的最新有效读数及测量时间；若某项测量时间距当前超过 24 小时，会自动标注为**已过期**；缺失项明确提示没有数据。 |
