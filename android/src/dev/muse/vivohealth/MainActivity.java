package dev.muse.vivohealth;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Single-screen status + settings, Apple-Health-inspired card layout.
 * Framework views only, no AndroidX.
 */
public class MainActivity extends Activity {
    private SettingsStore settings;
    private TextView permissionView;
    private TextView sleepValue;
    private TextView sleepDetail;
    private TextView heartValue;
    private TextView heartDetail;
    private TextView activityValue;
    private TextView activityDetail;
    private TextView syncDetail;
    private SleepBarView sleepBar;
    private StepsChartView stepsChart;
    private TextView chartCaption;
    private EditText urlField;
    private EditText codeField;
    private EditText tokenField;
    private TextView tokenLabel;

    private static final String BG = "#000000";
    private static final String CARD = "#1C1C1E";
    private static final String FIELD = "#1C1C1E";
    private static final String SECONDARY = "#98989F";
    private static final String INDIGO = "#5E5CE6";
    private static final String RED = "#FF375F";
    private static final String GREEN = "#30D158";
    private static final String ORANGE = "#FF9F0A";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new SettingsStore(this);
        SyncJobService.schedule(this);
        SyncAlarm.schedule(this);
        HeartSampleAlarm.schedule(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(30), dp(20), dp(24));
        root.setBackgroundColor(Color.parseColor(BG));

        TextView title = text("健康", 34, "#FFFFFF", true);
        root.addView(title);
        TextView subtitle = text("Muse Health Bridge · 每小时自动同步", 14, SECONDARY, false);
        root.addView(subtitle);
        permissionView = text("", 13, SECONDARY, false);
        LinearLayout.LayoutParams permParams = margins();
        permParams.topMargin = dp(6);
        root.addView(permissionView, permParams);

        // Sleep card
        LinearLayout sleepCard = card();
        sleepCard.addView(sectionHeader("☾", INDIGO, "睡眠"));
        sleepValue = text("—", 30, "#FFFFFF", true);
        sleepCard.addView(sleepValue, topMargin(8));
        sleepDetail = text("", 14, SECONDARY, false);
        sleepDetail.setLineSpacing(0, 1.3f);
        sleepCard.addView(sleepDetail, topMargin(4));
        sleepBar = new SleepBarView(this);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(12));
        barParams.topMargin = dp(14);
        sleepCard.addView(sleepBar, barParams);
        TextView legend = text("深睡 · 浅睡 · REM · 清醒", 11, SECONDARY, false);
        legend.setGravity(Gravity.CENTER);
        sleepCard.addView(legend, topMargin(6));
        root.addView(sleepCard, margins());

        // Heart card
        LinearLayout heartCard = card();
        heartCard.addView(sectionHeader("♥", RED, "心率"));
        heartValue = text("—", 30, "#FFFFFF", true);
        heartCard.addView(heartValue, topMargin(8));
        heartDetail = text("", 14, SECONDARY, false);
        heartDetail.setLineSpacing(0, 1.3f);
        heartCard.addView(heartDetail, topMargin(4));
        root.addView(heartCard, margins());

        // Activity card
        LinearLayout activityCard = card();
        activityCard.addView(sectionHeader("●", GREEN, "活动"));
        activityValue = text("—", 30, "#FFFFFF", true);
        activityCard.addView(activityValue, topMargin(8));
        activityDetail = text("", 14, SECONDARY, false);
        activityDetail.setLineSpacing(0, 1.3f);
        activityCard.addView(activityDetail, topMargin(4));
        stepsChart = new StepsChartView(this);
        LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(72));
        chartParams.topMargin = dp(14);
        activityCard.addView(stepsChart, chartParams);
        chartCaption = text("", 11, SECONDARY, false);
        chartCaption.setGravity(Gravity.CENTER);
        activityCard.addView(chartCaption, topMargin(6));
        root.addView(activityCard, margins());

        // Sync card
        LinearLayout syncCard = card();
        syncCard.addView(sectionHeader("↻", ORANGE, "同步"));
        syncDetail = text("", 14, SECONDARY, false);
        syncDetail.setLineSpacing(0, 1.3f);
        syncCard.addView(syncDetail, topMargin(8));
        root.addView(syncCard, margins());

        Button readButton = new Button(this);
        readButton.setText("立即读取");
        styleButton(readButton, false);
        readButton.setOnClickListener(v -> refreshStatus());
        root.addView(readButton, margins());

        Button uploadButton = new Button(this);
        uploadButton.setText("立即读取并上传");
        styleButton(uploadButton, true);
        uploadButton.setOnClickListener(v -> {
            uploadButton.setEnabled(false);
            new Thread(() -> {
                String result = new Uploader(this).syncNow();
                runOnUiThread(() -> {
                    uploadButton.setEnabled(true);
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                    refreshStatus();
                });
            }).start();
        });
        root.addView(uploadButton, margins());

        TextView settingsTitle = text("设置", 22, "#FFFFFF", true);
        LinearLayout.LayoutParams settingsParams = margins();
        settingsParams.topMargin = dp(28);
        root.addView(settingsTitle, settingsParams);

        TextView urlLabel = label("服务器地址（https://…，中转域名）");
        root.addView(urlLabel, margins());
        urlField = new EditText(this);
        urlField.setSingleLine(true);
        urlField.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setText(settings.serverUrl());
        styleField(urlField);
        root.addView(urlField, topMargin(6));

        TextView codeLabel = label("配对码（Muse 给的 6 位数字，15 分钟内有效）");
        root.addView(codeLabel, margins());
        codeField = new EditText(this);
        codeField.setSingleLine(true);
        codeField.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        styleField(codeField);
        root.addView(codeField, topMargin(6));

        Button pairButton = new Button(this);
        pairButton.setText("配对");
        styleButton(pairButton, false);
        pairButton.setOnClickListener(v -> {
            String url = urlField.getText().toString().trim();
            String code = codeField.getText().toString().trim();
            pairButton.setEnabled(false);
            new Thread(() -> {
                String result = new PairingClient(settings).pair(url, code);
                runOnUiThread(() -> {
                    pairButton.setEnabled(true);
                    if (result.startsWith("配对成功")) {
                        codeField.setText("");
                        tokenLabel.setText("上传令牌（已保存，留空不改）");
                    }
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                    refreshStatus();
                });
            }).start();
        });
        root.addView(pairButton, margins());

        tokenLabel = label(settings.hasToken()
                ? "上传令牌（已保存，留空不改）" : "上传令牌（手动填写，一般不用）");
        root.addView(tokenLabel, margins());
        tokenField = new EditText(this);
        tokenField.setSingleLine(true);
        tokenField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        styleField(tokenField);
        root.addView(tokenField, topMargin(6));

        Button saveButton = new Button(this);
        saveButton.setText("保存设置");
        styleButton(saveButton, false);
        saveButton.setOnClickListener(v -> saveSettings());
        root.addView(saveButton, margins());

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor(BG));
        scroll.addView(root);
        setContentView(scroll);
        refreshStatus();
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(rounded(CARD, 20));
        return card;
    }

    private LinearLayout sectionHeader(String glyph, String color, String name) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView icon = text(glyph, 15, color, true);
        header.addView(icon);
        TextView label = text(name, 15, color, true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(7);
        header.addView(label, params);
        return header;
    }

    private TextView text(String value, int sizeSp, String color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(Color.parseColor(color));
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private TextView label(String value) {
        return text(value, 13, SECONDARY, false);
    }

    private LinearLayout.LayoutParams margins() {
        return topMargin(14);
    }

    private LinearLayout.LayoutParams topMargin(int marginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(marginDp);
        return params;
    }

    private void saveSettings() {
        String url = urlField.getText().toString().trim();
        if (!url.isEmpty() && !url.startsWith("https://")) {
            Toast.makeText(this, "地址必须以 https:// 开头", Toast.LENGTH_LONG).show();
            return;
        }
        settings.setServerUrl(url);
        String token = tokenField.getText().toString().trim();
        if (!token.isEmpty()) {
            try {
                settings.setToken(token);
                tokenField.setText("");
            } catch (Exception e) {
                Toast.makeText(this, "令牌保存失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
        }
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        refreshStatus();
    }

    private void refreshStatus() {
        new Thread(() -> {
            JSONObject batch = null;
            String error = null;
            try {
                batch = new HealthReader(this).readBatch();
            } catch (Exception e) {
                error = "读取失败：" + e.getClass().getSimpleName() + " " + e.getMessage();
            }
            JSONObject shown = batch;
            String shownError = error;
            int queue = new Uploader(this).queueSize();
            String lastUpload = settings.lastUpload();
            long nextAlarm = settings.nextAlarmMs();
            long[] buckets = new HistoryStore(this)
                    .hourlyStepDeltas(System.currentTimeMillis());
            runOnUiThread(() -> render(shown, shownError, queue, lastUpload,
                    nextAlarm, buckets));
        }).start();
    }

    private void render(JSONObject batch, String error, int queue, String lastUpload,
                        long nextAlarmMs, long[] stepBuckets) {
        if (batch == null) {
            permissionView.setText(error == null ? "" : error);
            return;
        }
        String cap = batch.optString("capability", "ERROR");
        if ("GRANTED".equals(cap)) {
            permissionView.setText("权限状态：已授权");
        } else if ("NOT_GRANTED".equals(cap)) {
            permissionView.setText("权限状态：未授权，睡眠/心率读不到（用电脑 ADB 授权一次）");
        } else if ("UNSUPPORTED".equals(cap)) {
            permissionView.setText("权限状态：这台手机上没有 vivo健康私有接口");
        } else {
            permissionView.setText("权限状态：" + cap);
        }

        JSONObject sleep = batch.optJSONObject("sleep");
        JSONObject cachedNight = batch.optJSONObject("cached_night_sleep");
        // Prefer the full-night record: when the latest record is a nap,
        // show the cached night (labelled) instead of the nap.
        boolean showCached = !HealthReader.isFullNight(sleep)
                && cachedNight != null
                && "PASS".equals(cachedNight.optString("status"));
        JSONObject shownSleep = showCached ? cachedNight : sleep;
        if (shownSleep != null && "PASS".equals(shownSleep.optString("status"))) {
            long total = shownSleep.optLong("total_duration_ms");
            if (total <= 0) total = shownSleep.optLong("night_sleep_duration_ms");
            sleepValue.setText(hours(total));
            StringBuilder detail = new StringBuilder();
            detail.append(time(shownSleep.optLong("sleep_start_ms")))
                    .append(" → ").append(time(shownSleep.optLong("sleep_end_ms")));
            if (!shownSleep.isNull("score") && shownSleep.optLong("score") > 0) {
                detail.append(" · 评分 ").append(shownSleep.optLong("score"));
            }
            detail.append("\n深睡 ").append(hours(shownSleep.optLong("deep_sleep_duration_ms")))
                    .append(" · 浅睡 ").append(hours(shownSleep.optLong("light_sleep_duration_ms")))
                    .append(" · REM ").append(hours(shownSleep.optLong("rem_sleep_duration_ms")));
            if (showCached) {
                detail.append("\n整夜记录（缓存于 ")
                        .append(time(cachedNight.optLong("cached_at_ms"))).append("）");
                if (sleep != null && "PASS".equals(sleep.optString("status"))) {
                    detail.append(" · 最新为午睡 ")
                            .append(hours(sleep.optLong("total_duration_ms")));
                }
            }
            sleepDetail.setText(detail.toString());
            sleepBar.setStages(
                    shownSleep.optLong("deep_sleep_duration_ms"),
                    shownSleep.optLong("light_sleep_duration_ms"),
                    shownSleep.optLong("rem_sleep_duration_ms"),
                    shownSleep.optLong("awake_duration_ms"));
        } else {
            sleepValue.setText("—");
            sleepDetail.setText(sleep == null ? "暂无数据"
                    : sleep.optString("status", "NO_DATA"));
            sleepBar.setStages(0, 0, 0, 0);
        }

        JSONObject vitals = batch.optJSONObject("vitals");
        JSONObject heart = vitals == null ? null : vitals.optJSONObject("heart_rate");
        if (heart != null && "PASS".equals(heart.optString("status"))) {
            heartValue.setText((long) heart.optDouble("value") + " bpm");
            heartDetail.setText("测量于 " + time(heart.optLong("source_ts_ms"))
                    + "\n血氧 " + vitalText(vitals.optJSONObject("spo2"), "%")
                    + "\n压力 " + vitalText(vitals.optJSONObject("stress"), ""));
        } else {
            heartValue.setText("—");
            heartDetail.setText("暂无数据");
        }

        JSONObject activity = batch.optJSONObject("today_activity");
        if (activity != null && "PASS".equals(activity.optString("status"))) {
            activityValue.setText(activity.isNull("steps") ? "—"
                    : (long) activity.optDouble("steps") + " 步");
            StringBuilder detail = new StringBuilder();
            if (!activity.isNull("distance_m")) {
                detail.append("距离 ").append((long) activity.optDouble("distance_m")).append(" 米");
            }
            if (!activity.isNull("calories_kcal")) {
                if (detail.length() > 0) detail.append("\n");
                detail.append("卡路里 ").append((long) activity.optDouble("calories_kcal")).append(" 千卡");
            }
            activityDetail.setText(detail.toString());
        } else {
            activityValue.setText("—");
            activityDetail.setText(activity == null ? "暂无数据"
                    : activity.optString("status", "NO_DATA"));
        }

        stepsChart.setBuckets(stepBuckets);
        if (stepBuckets == null) {
            chartCaption.setText("近 24 小时步数 · 暂无历史，同步几次后显示");
        } else {
            long peak = 0;
            for (long bucket : stepBuckets) peak = Math.max(peak, bucket);
            chartCaption.setText("近 24 小时步数（每小时增量，最高 " + peak + " 步）");
        }

        String nextSync = nextAlarmMs > 0
                ? "下一次自动同步：预计 " + time(nextAlarmMs)
                : "下一次自动同步：打开 App 后挂载";
        syncDetail.setText("待上传队列：" + queue + " 批"
                + "\n上次上传：" + lastUpload
                + "\n后台同步：每小时一次（闹钟唤醒）"
                + "\n" + nextSync);
    }

    private String vitalText(JSONObject vital, String unit) {
        if (vital == null || !"PASS".equals(vital.optString("status"))) return "暂无数据";
        return (long) vital.optDouble("value") + " " + unit
                + "（" + time(vital.optLong("source_ts_ms")) + "）";
    }

    private String time(long epochMs) {
        if (epochMs <= 0) return "—";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(epochMs));
    }

    private String hours(long ms) {
        if (ms <= 0) return "—";
        return String.format(Locale.CHINA, "%.1f 小时", ms / 3600000.0);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(String color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(Color.parseColor(color));
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private void styleButton(Button button, boolean primary) {
        button.setTextSize(16);
        button.setAllCaps(false);
        button.setTextColor(primary ? Color.WHITE : Color.parseColor("#0A84FF"));
        button.setBackground(rounded(primary ? "#0A84FF" : CARD, 14));
        button.setPadding(dp(16), dp(13), dp(16), dp(13));
    }

    private void styleField(EditText field) {
        field.setTextColor(Color.WHITE);
        field.setHintTextColor(Color.parseColor("#636366"));
        field.setBackground(rounded(FIELD, 12));
        field.setPadding(dp(14), dp(12), dp(14), dp(12));
        field.setTextSize(14);
    }

    /** Proportional sleep-stage bar: deep / light / REM / awake. */
    static class SleepBarView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] colors = {
                Color.parseColor("#3B6FE0"), Color.parseColor("#7FB2F0"),
                Color.parseColor("#2EC4A6"), Color.parseColor("#F2B25C")};
        private long[] stages = new long[4];

        SleepBarView(Context context) {
            super(context);
        }

        void setStages(long deep, long light, long rem, long awake) {
            stages = new long[]{deep, light, rem, awake};
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            long total = 0;
            for (long stage : stages) total += Math.max(0, stage);
            float width = getWidth();
            float height = getHeight();
            if (total <= 0) {
                paint.setColor(Color.parseColor("#2C2C2E"));
                canvas.drawRoundRect(new RectF(0, 0, width, height), height / 2, height / 2, paint);
                return;
            }
            float x = 0;
            for (int i = 0; i < stages.length; i++) {
                if (stages[i] <= 0) continue;
                float segment = width * stages[i] / total;
                paint.setColor(colors[i]);
                canvas.drawRect(x, 0, Math.min(width, x + segment), height, paint);
                x += segment;
            }
        }
    }

    /** Last-24-hours hourly step increments, Apple-Health green bars. */
    static class StepsChartView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long[] buckets;

        StepsChartView(Context context) {
            super(context);
        }

        void setBuckets(long[] buckets) {
            this.buckets = buckets;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth();
            float height = getHeight();
            // Baseline
            paint.setColor(Color.parseColor("#2C2C2E"));
            canvas.drawRect(0, height - 2, width, height, paint);
            if (buckets == null) return;
            long peak = 0;
            for (long bucket : buckets) peak = Math.max(peak, bucket);
            if (peak <= 0) return;
            float slot = width / buckets.length;
            float barWidth = slot * 0.55f;
            paint.setColor(Color.parseColor(GREEN));
            for (int i = 0; i < buckets.length; i++) {
                if (buckets[i] <= 0) continue;
                float barHeight = (height - 6) * buckets[i] / peak;
                float left = i * slot + (slot - barWidth) / 2;
                canvas.drawRoundRect(
                        new RectF(left, height - 2 - barHeight, left + barWidth, height - 2),
                        barWidth / 2, barWidth / 2, paint);
            }
        }
    }
}
