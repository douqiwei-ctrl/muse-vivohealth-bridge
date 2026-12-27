#!/usr/bin/env node

import fs from "node:fs/promises";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import os from "node:os";
import path from "node:path";
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import {
  registerAppResource,
  registerAppTool,
  RESOURCE_MIME_TYPE,
} from "@modelcontextprotocol/ext-apps/server";

const TWENTY_FOUR_HOURS_MS = 24 * 60 * 60 * 1000;

function resolveStorePath() {
  const raw = process.env.HEALTH_STORE?.trim() || "./batches.jsonl";
  if (raw === "~" || raw.startsWith("~/")) {
    return path.join(os.homedir(), raw.slice(1));
  }
  return path.resolve(raw);
}

function isFiniteNumber(value) {
  return typeof value === "number" && Number.isFinite(value);
}

function isValidTimeZone(tz) {
  if (!tz || typeof tz !== "string") return false;
  try {
    Intl.DateTimeFormat(undefined, { timeZone: tz });
    return true;
  } catch {
    return false;
  }
}

function formatTimestamp(ms, timezone) {
  if (!isFiniteNumber(ms)) {
    return "时间未知";
  }
  const date = new Date(ms);
  const tz = isValidTimeZone(timezone) ? timezone : "UTC";
  try {
    const formatted = new Intl.DateTimeFormat("zh-CN", {
      timeZone: tz,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
      hour12: false,
    }).format(date);
    return `${formatted} (${tz})`;
  } catch {
    return `${date.toISOString()} (UTC)`;
  }
}

function formatDurationHours(ms) {
  if (!isFiniteNumber(ms) || ms < 0) {
    return "未记录";
  }
  const hours = ms / 3_600_000;
  const totalMinutes = Math.round(ms / 60_000);
  const wholeHours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  return `${hours.toFixed(2)} 小时（${wholeHours} 小时 ${minutes} 分钟）`;
}

async function loadBatches() {
  const storePath = resolveStorePath();
  let content;

  try {
    content = await fs.readFile(storePath, "utf8");
  } catch (err) {
    if (err && err.code === "ENOENT") {
      return {
        storePath,
        batches: [],
        error: `数据文件不存在：${storePath}`,
      };
    }
    return {
      storePath,
      batches: [],
      error: `读取数据文件失败：${err.message}`,
    };
  }

  const lines = content.split(/\r?\n/);
  const batches = [];

  lines.forEach((line, index) => {
    const trimmed = line.trim();
    if (!trimmed) return;
    try {
      const parsed = JSON.parse(trimmed);
      if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
        const data =
          parsed.payload && typeof parsed.payload === "object" && !Array.isArray(parsed.payload)
            ? parsed.payload
            : parsed;
        batches.push({ data, lineIndex: index });
      }
    } catch (err) {
      console.error(
        `[muse-vivohealth-mcp] 跳过第 ${index + 1} 行无效 JSON: ${err.message}`
      );
    }
  });

  // 按 sent_at 升序排列；若缺失或相同则保留文件行序（越靠后越新）
  batches.sort((a, b) => {
    const tsA = isFiniteNumber(a.data.sent_at) ? a.data.sent_at : -Infinity;
    const tsB = isFiniteNumber(b.data.sent_at) ? b.data.sent_at : -Infinity;
    if (tsA !== tsB) return tsA - tsB;
    return a.lineIndex - b.lineIndex;
  });

  return { storePath, batches, error: null };
}

function textResult(text, structuredContent) {
  const result = { content: [{ type: "text", text }] };
  if (structuredContent) result.structuredContent = structuredContent;
  return result;
}

function unavailable(kind, message) {
  return textResult(message, { kind, available: false, message });
}

const server = new McpServer({
  name: "muse-vivohealth-bridge",
  version: "1.1.0",
});

// MCP Apps UI cards (SEP-1865). Text results stay primary; hosts without
// UI support simply ignore the ui:// resources and structuredContent.
const UI_CARDS = [
  ["Sleep Card", "ui://vivohealth/sleep.html", "sleep.html"],
  ["Activity Card", "ui://vivohealth/activity.html", "activity.html"],
  ["Vitals Card", "ui://vivohealth/vitals.html", "vitals.html"],
];
for (const [name, uri, file] of UI_CARDS) {
  const html = readFileSync(
    fileURLToPath(new URL(`./ui/${file}`, import.meta.url)),
    "utf8"
  );
  registerAppResource(server, name, uri, { mimeType: RESOURCE_MIME_TYPE }, async () => ({
    contents: [{ uri, mimeType: RESOURCE_MIME_TYPE, text: html }],
  }));
}

registerAppTool(
  server,
  "get_latest_sleep",
  {
    description:
      "获取最新一晚的睡眠记录，包含换算后的小时时长、本地时区入睡/醒来时间及睡眠评分。",
    _meta: { ui: { resourceUri: "ui://vivohealth/sleep.html" } },
  },
  async () => {
    const { batches, error } = await loadBatches();
    if (error) {
      return unavailable("sleep", `没有可用的睡眠数据（${error}）。`);
    }
    if (batches.length === 0) {
      return unavailable("sleep", "没有可用的睡眠数据（数据文件中尚无任何记录）。");
    }

    // Prefer a full-night record: cached_night_sleep (kept by the app when a
    // nap overwrote the latest record) competes with sleep by sleep_end_ms.
    let best = null;
    for (const { data } of batches) {
      for (const [field, cached] of [["sleep", false], ["cached_night_sleep", true]]) {
        const candidate = data[field];
        if (!candidate || typeof candidate !== "object" || candidate.status !== "PASS") continue;
        const endMs = isFiniteNumber(candidate.sleep_end_ms) ? candidate.sleep_end_ms : -Infinity;
        const fullNight =
          (isFiniteNumber(candidate.night_sleep_duration_ms) &&
            candidate.night_sleep_duration_ms >= 3 * 3600000) ||
          (isFiniteNumber(candidate.total_duration_ms) &&
            candidate.total_duration_ms >= 3 * 3600000);
        const rank = fullNight ? 1 : 0;
        if (
          !best ||
          rank > best.rank ||
          (rank === best.rank &&
            (endMs > best.endMs || (endMs === best.endMs && best.cached && !cached)))
        ) {
          best = { data, sleep: candidate, cached, endMs, rank };
        }
      }
    }

    if (!best) {
      return unavailable("sleep", "没有可用的睡眠数据（同步记录中未包含 sleep 数据）。");
    }

    const { data, sleep, cached } = best;
    const tz = data.timezone;

    const sourceDay =
      typeof sleep.source_day === "string" && sleep.source_day.trim()
        ? sleep.source_day.trim()
        : "未记录";
    const scoreText = isFiniteNumber(sleep.score) ? `${sleep.score} 分` : "未记录";

    const lines = [
      `最新睡眠记录（归属日期：${sourceDay}${cached ? "，整夜缓存记录" : ""}）`,
      `- 睡眠评分：${scoreText}`,
      `- 入睡时间：${formatTimestamp(sleep.sleep_start_ms, tz)}`,
      `- 醒来时间：${formatTimestamp(sleep.sleep_end_ms, tz)}`,
      `- 总睡眠时长：${formatDurationHours(sleep.total_duration_ms)}`,
      `- 浅睡时长：${formatDurationHours(sleep.light_sleep_duration_ms)}`,
      `- 深睡时长：${formatDurationHours(sleep.deep_sleep_duration_ms)}`,
      `- REM 睡眠时长：${formatDurationHours(sleep.rem_sleep_duration_ms)}`,
      `- 清醒时长：${formatDurationHours(sleep.awake_duration_ms)}`,
      `- 数据同步时间：${formatTimestamp(data.sent_at, tz)}`,
    ];

    return textResult(lines.join("\n"), {
      kind: "sleep",
      available: true,
      cached,
      source_day: sourceDay,
      sleep_start_text: formatTimestamp(sleep.sleep_start_ms, tz),
      sleep_end_text: formatTimestamp(sleep.sleep_end_ms, tz),
      sleep: {
        total_duration_ms: sleep.total_duration_ms ?? null,
        deep_sleep_duration_ms: sleep.deep_sleep_duration_ms ?? null,
        light_sleep_duration_ms: sleep.light_sleep_duration_ms ?? null,
        rem_sleep_duration_ms: sleep.rem_sleep_duration_ms ?? null,
        awake_duration_ms: sleep.awake_duration_ms ?? null,
        score: isFiniteNumber(sleep.score) ? sleep.score : null,
      },
    });
  }
);

registerAppTool(
  server,
  "get_today_activity",
  {
    description: "获取最新同步的今日活动数据（步数、距离、卡路里），并注明数据时间。",
    _meta: { ui: { resourceUri: "ui://vivohealth/activity.html" } },
  },
  async () => {
    const { batches, error } = await loadBatches();
    if (error) {
      return unavailable("activity", `没有可用的活动数据（${error}）。`);
    }
    if (batches.length === 0) {
      return unavailable("activity", "没有可用的活动数据（数据文件中尚无任何记录）。");
    }

    const latestActivityEntry = [...batches]
      .reverse()
      .find(
        ({ data }) =>
          data.today_activity &&
          typeof data.today_activity === "object" &&
          data.today_activity.status === "PASS"
      );

    if (!latestActivityEntry) {
      return unavailable(
        "activity",
        "没有可用的活动数据（同步记录中未包含 today_activity 数据）。"
      );
    }

    const { data } = latestActivityEntry;
    const activity = data.today_activity;
    const tz = data.timezone;

    if (typeof activity.status === "string" && activity.status !== "PASS") {
      return unavailable(
        "activity",
        `没有可用的有效活动数据（状态为 ${activity.status}，非 PASS，未返回数值）。`
      );
    }

    const hasSteps = isFiniteNumber(activity.steps);
    const hasDistance = isFiniteNumber(activity.distance_m);
    const hasCalories = isFiniteNumber(activity.calories_kcal);

    if (!hasSteps && !hasDistance && !hasCalories) {
      return unavailable(
        "activity",
        "没有可用的活动数据（today_activity 中步数、距离和卡路里均缺失）。"
      );
    }

    const stepsText = hasSteps ? `${activity.steps} 步` : "未记录";
    const distanceText = hasDistance
      ? `${activity.distance_m} 米（${(activity.distance_m / 1000).toFixed(2)} 公里）`
      : "未记录";
    const caloriesText = hasCalories
      ? `${activity.calories_kcal} kcal`
      : "未记录";

    const lines = [
      "最新活动数据",
      `- 步数：${stepsText}`,
      `- 距离：${distanceText}`,
      `- 卡路里：${caloriesText}`,
      `- 数据时间：${formatTimestamp(data.sent_at, tz)}`,
    ];

    return textResult(lines.join("\n"), {
      kind: "activity",
      available: true,
      data_time_text: formatTimestamp(data.sent_at, tz),
      activity: {
        steps: hasSteps ? activity.steps : null,
        distance_m: hasDistance ? activity.distance_m : null,
        calories_kcal: hasCalories ? activity.calories_kcal : null,
      },
    });
  }
);

registerAppTool(
  server,
  "get_latest_vitals",
  {
    description:
      "获取最新的心率、血氧和压力指标，注明各自测量时间，并对超过 24 小时的指标标注为过期；批次带 heart_history 时附近 24 小时心率曲线摘要（采样点数、最低/最高/平均）。",
    _meta: { ui: { resourceUri: "ui://vivohealth/vitals.html" } },
  },
  async () => {
    const { batches, error } = await loadBatches();
    if (error) {
      return unavailable("vitals", `没有可用的体征数据（${error}）。`);
    }
    if (batches.length === 0) {
      return unavailable("vitals", "没有可用的体征数据（数据文件中尚无任何记录）。");
    }

    const metrics = [
      { key: "heart_rate", label: "心率", defaultUnit: "bpm" },
      { key: "spo2", label: "血氧", defaultUnit: "%" },
      { key: "stress", label: "压力", defaultUnit: "score" },
    ];

    const nowMs = Date.now();
    const lines = ["最新体征数据"];
    const structuredMetrics = [];
    let validCount = 0;

    for (const metric of metrics) {
      let bestCandidate = null;

      for (const entry of batches) {
        const vitals = entry.data.vitals;
        if (!vitals || typeof vitals !== "object") continue;

        const item = vitals[metric.key];
        if (!item || typeof item !== "object") continue;
        if (typeof item.status === "string" && item.status !== "PASS") continue;
        if (!isFiniteNumber(item.value)) continue;

        const hasSourceTs = isFiniteNumber(item.source_ts_ms);
        const effectiveTs = hasSourceTs
          ? item.source_ts_ms
          : isFiniteNumber(entry.data.sent_at)
            ? entry.data.sent_at
            : -Infinity;

        if (
          !bestCandidate ||
          effectiveTs > bestCandidate.effectiveTs ||
          (effectiveTs === bestCandidate.effectiveTs &&
            entry.lineIndex > bestCandidate.lineIndex)
        ) {
          bestCandidate = {
            item,
            tz: entry.data.timezone,
            hasSourceTs,
            effectiveTs,
            lineIndex: entry.lineIndex,
          };
        }
      }

      if (!bestCandidate) {
        lines.push(`- ${metric.label}：没有数据`);
        structuredMetrics.push({ key: metric.key, label: metric.label, available: false });
        continue;
      }

      validCount += 1;
      const { item, tz, hasSourceTs, effectiveTs } = bestCandidate;
      const unit =
        typeof item.unit === "string" && item.unit.trim()
          ? item.unit.trim()
          : metric.defaultUnit;

      const tsText = formatTimestamp(effectiveTs, tz);
      const tsNote = hasSourceTs ? "" : "，使用批次同步时间";

      let statusNote = "";
      if (isFiniteNumber(effectiveTs)) {
        const ageMs = nowMs - effectiveTs;
        if (ageMs > TWENTY_FOUR_HOURS_MS) {
          const ageHours = (ageMs / 3_600_000).toFixed(1);
          statusNote = ` [已过期：超过 24 小时，距今约 ${ageHours} 小时]`;
        }
      } else {
        statusNote = " [测量时间未知，无法判断是否过期]";
      }

      lines.push(
        `- ${metric.label}：${item.value} ${unit}（测量时间：${tsText}${tsNote}）${statusNote}`
      );
      structuredMetrics.push({
        key: metric.key,
        label: metric.label,
        available: true,
        value: item.value,
        unit,
        time_text: tsText,
        expired: isFiniteNumber(effectiveTs) && nowMs - effectiveTs > TWENTY_FOUR_HOURS_MS,
      });
    }

    // Heart-rate curve: batches may carry "heart_history"
    // ([{ts_ms, bpm}], last 24 h of 15-minute samples). Merge across
    // batches, dedupe by timestamp, summarise the last 24 hours.
    const curveByTs = new Map();
    for (const entry of batches) {
      const history = entry.data.heart_history;
      if (!Array.isArray(history)) continue;
      for (const point of history) {
        if (!point || typeof point !== "object") continue;
        if (!isFiniteNumber(point.ts_ms) || !isFiniteNumber(point.bpm)) continue;
        if (point.ts_ms <= 0 || point.bpm <= 0) continue;
        curveByTs.set(point.ts_ms, point.bpm);
      }
    }
    const curvePoints = [...curveByTs.entries()]
      .filter(([ts]) => ts >= nowMs - TWENTY_FOUR_HOURS_MS)
      .sort((a, b) => a[0] - b[0]);
    let heartCurve = null;
    if (curvePoints.length > 0) {
      const values = curvePoints.map(([, bpm]) => bpm);
      const avg = values.reduce((sum, v) => sum + v, 0) / values.length;
      heartCurve = {
        count: curvePoints.length,
        min_bpm: Math.min(...values),
        max_bpm: Math.max(...values),
        avg_bpm: Math.round(avg * 10) / 10,
        from_ts_ms: curvePoints[0][0],
        to_ts_ms: curvePoints[curvePoints.length - 1][0],
        points: curvePoints.map(([ts_ms, bpm]) => ({ ts_ms, bpm })),
      };
      lines.push(
        `- 心率曲线（近 24 小时，${heartCurve.count} 个采样点）：` +
          `最低 ${heartCurve.min_bpm}、最高 ${heartCurve.max_bpm}、` +
          `平均 ${heartCurve.avg_bpm} bpm`
      );
    }

    if (validCount === 0 && !heartCurve) {
      return unavailable(
        "vitals",
        "没有可用的体征数据（心率、血氧和压力均无有效测量记录）。"
      );
    }

    return textResult(lines.join("\n"), {
      kind: "vitals",
      available: true,
      metrics: structuredMetrics,
      heart_curve_24h: heartCurve,
    });
  }
);

async function main() {
  const transport = new StdioServerTransport();
  await server.connect(transport);
  console.error(
    `[muse-vivohealth-mcp] Running on stdio (HEALTH_STORE=${resolveStorePath()})`
  );
}

main().catch((err) => {
  console.error("[muse-vivohealth-mcp] Fatal error:", err);
  process.exit(1);
});
