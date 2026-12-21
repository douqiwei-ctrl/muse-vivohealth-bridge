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

/** Single-screen status + settings. Framework views only, no AndroidX. */
public class MainActivity extends Activity {
    private SettingsStore settings;
    private TextView statusView;
    private EditText urlField;
    private EditText codeField;
    private EditText tokenField;
    private TextView tokenLabel;
    private SleepBarView sleepBar;
    private volatile long[] sleepStages = new long[4];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new SettingsStore(this);
        SyncJobService.schedule(this);
        SyncAlarm.schedule(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(28), pad, pad);
        root.setBackgroundColor(Color.parseColor("#0E1526"));

        TextView title = new TextView(this);
        title.setText("Muse 健康桥");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("手表数据 · 每小时自动同步");
        subtitle.setTextSize(13);
        subtitle.setTextColor(Color.parseColor("#8FA3C8"));
        root.addView(subtitle);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(rounded("#16213C", 18));
        statusView = new TextView(this);
        statusView.setTextSize(15);
        statusView.setTextColor(Color.parseColor("#E6EDF7"));
        statusView.setLineSpacing(0, 1.25f);
        card.addView(statusView);
        sleepBar = new SleepBarView(this);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(14));
        barParams.topMargin = dp(14);
        card.addView(sleepBar, barParams);
        TextView legend = new TextView(this);
        legend.setText("深睡 · 浅睡 · REM · 清醒");
        legend.setTextSize(11);
        legend.setTextColor(Color.parseColor("#8FA3C8"));
        legend.setGravity(Gravity.CENTER);
        card.addView(legend);
        root.addView(card, margins());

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

        TextView urlLabel = new TextView(this);
        urlLabel.setText("服务器地址（https://…，中转域名）");
        urlLabel.setTextColor(Color.parseColor("#8FA3C8"));
        urlLabel.setTextSize(13);
        root.addView(urlLabel, margins());
        urlField = new EditText(this);
        urlField.setSingleLine(true);
        urlField.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setText(settings.serverUrl());
        styleField(urlField);
        root.addView(urlField);

        TextView codeLabel = new TextView(this);
        codeLabel.setText("配对码（Muse 给的 6 位数字，15 分钟内有效）");
        codeLabel.setTextColor(Color.parseColor("#8FA3C8"));
        codeLabel.setTextSize(13);
        root.addView(codeLabel, margins());
        codeField = new EditText(this);
        codeField.setSingleLine(true);
        codeField.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        styleField(codeField);
        root.addView(codeField);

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

        tokenLabel = new TextView(this);
        tokenLabel.setTextColor(Color.parseColor("#8FA3C8"));
        tokenLabel.setTextSize(13);
        tokenLabel.setText(settings.hasToken()
                ? "上传令牌（已保存，留空不改）" : "上传令牌（手动填写，一般不用）");
        root.addView(tokenLabel, margins());
        tokenField = new EditText(this);
        tokenField.setSingleLine(true);
        tokenField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        styleField(tokenField);
        root.addView(tokenField);

        Button saveButton = new Button(this);
        saveButton.setText("保存设置");
        styleButton(saveButton, false);
        saveButton.setOnClickListener(v -> saveSettings());
        root.addView(saveButton, margins());

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0E1526"));
        scroll.addView(root);
        setContentView(scroll);
        refreshStatus();
    }

    private LinearLayout.LayoutParams margins() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = (int) (12 * getResources().getDisplayMetrics().density);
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
            String text;
            try {
                HealthReader reader = new HealthReader(this);
                JSONObject batch = reader.readBatch();
                text = describe(batch);
            } catch (Exception e) {
                text = "读取失败：" + e.getClass().getSimpleName() + " " + e.getMessage();
            }
            String shown = text + "\n\n待上传队列：" + new Uploader(this).queueSize()
                    + " 批\n上次上传：" + settings.lastUpload()
                    + "\n后台同步：每小时一次（系统可能延迟）";
            long[] stages = sleepStages;
            runOnUiThread(() -> {
                statusView.setText(shown);
                sleepBar.setStages(stages[0], stages[1], stages[2], stages[3]);
            });
        }).start();
    }

    private String describe(JSONObject batch) {
        StringBuilder sb = new StringBuilder();
        String cap = batch.optString("capability", "ERROR");
        sb.append("权限状态：").append(cap);
        if ("NOT_GRANTED".equals(cap)) {
            sb.append("\n（还没授权，睡眠/心率读不到；按说明用电脑 ADB 授权一次）");
        } else if ("UNSUPPORTED".equals(cap)) {
            sb.append("\n（这台手机上没有 vivo健康私有接口）");
        }
        JSONObject sleep = batch.optJSONObject("sleep");
        if (sleep != null) {
            sleepStages = new long[]{
                    sleep.optLong("deep_sleep_duration_ms"),
                    sleep.optLong("light_sleep_duration_ms"),
                    sleep.optLong("rem_sleep_duration_ms"),
                    sleep.optLong("awake_duration_ms")};
        }
        if (sleep != null && "PASS".equals(sleep.optString("status"))) {
            sb.append("\n\n昨晚睡眠（").append(sleep.optString("source_day")).append("）");
            sb.append("\n入睡 ").append(time(sleep.optLong("sleep_start_ms")))
                    .append(" → 醒来 ").append(time(sleep.optLong("sleep_end_ms")));
            sb.append("\n总时长 ").append(hours(sleep.optLong("total_duration_ms")))
                    .append("，深睡 ").append(hours(sleep.optLong("deep_sleep_duration_ms")))
                    .append("，浅睡 ").append(hours(sleep.optLong("light_sleep_duration_ms")))
                    .append("，REM ").append(hours(sleep.optLong("rem_sleep_duration_ms")));
            if (!sleep.isNull("score")) sb.append("\n睡眠评分 ").append(sleep.optLong("score"));
        } else if (sleep != null) {
            sb.append("\n\n睡眠：").append(sleep.optString("status", "NO_DATA"));
        }
        JSONObject vitals = batch.optJSONObject("vitals");
        if (vitals != null) {
            sb.append("\n\n最新体征");
            sb.append("\n心率 ").append(vitalText(vitals.optJSONObject("heart_rate"), "bpm"));
            sb.append("\n血氧 ").append(vitalText(vitals.optJSONObject("spo2"), "%"));
            sb.append("\n压力 ").append(vitalText(vitals.optJSONObject("stress"), ""));
        }
        JSONObject activity = batch.optJSONObject("today_activity");
        if (activity != null && "PASS".equals(activity.optString("status"))) {
            sb.append("\n\n今日活动");
            if (!activity.isNull("steps")) sb.append("\n步数 ").append((long) activity.optDouble("steps"));
            if (!activity.isNull("distance_m")) sb.append("\n距离 ").append((long) activity.optDouble("distance_m")).append(" 米");
            if (!activity.isNull("calories_kcal")) sb.append("\n卡路里 ").append((long) activity.optDouble("calories_kcal")).append(" 千卡");
        } else if (activity != null) {
            sb.append("\n\n今日活动：").append(activity.optString("status", "NO_DATA"));
        }
        return sb.toString();
    }

    private String vitalText(JSONObject vital, String unit) {
        if (vital == null || !"PASS".equals(vital.optString("status"))) return "暂无数据";
        return vital.optDouble("value") + " " + unit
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
        button.setTextColor(primary ? Color.WHITE : Color.parseColor("#BFE3D8"));
        button.setBackground(rounded(primary ? "#0E9F7A" : "#1B2A4A", 14));
        button.setPadding(dp(16), dp(12), dp(16), dp(12));
    }

    private void styleField(EditText field) {
        field.setTextColor(Color.WHITE);
        field.setHintTextColor(Color.parseColor("#5E7196"));
        field.setBackground(rounded("#16213C", 12));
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
                paint.setColor(Color.parseColor("#24365E"));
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
}
