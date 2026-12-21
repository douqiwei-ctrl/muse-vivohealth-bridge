package dev.muse.vivohealth;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new SettingsStore(this);
        SyncJobService.schedule(this);
        SyncAlarm.schedule(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Muse 健康桥");
        title.setTextSize(22);
        root.addView(title);

        statusView = new TextView(this);
        statusView.setTextSize(15);
        root.addView(statusView, margins());

        Button readButton = new Button(this);
        readButton.setText("立即读取");
        readButton.setOnClickListener(v -> refreshStatus());
        root.addView(readButton, margins());

        Button uploadButton = new Button(this);
        uploadButton.setText("立即读取并上传");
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
        root.addView(urlLabel, margins());
        urlField = new EditText(this);
        urlField.setSingleLine(true);
        urlField.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setText(settings.serverUrl());
        root.addView(urlField);

        TextView codeLabel = new TextView(this);
        codeLabel.setText("配对码（Muse 给的 6 位数字，15 分钟内有效）");
        root.addView(codeLabel, margins());
        codeField = new EditText(this);
        codeField.setSingleLine(true);
        codeField.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(codeField);

        Button pairButton = new Button(this);
        pairButton.setText("配对");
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
        tokenLabel.setText(settings.hasToken()
                ? "上传令牌（已保存，留空不改）" : "上传令牌（手动填写，一般不用）");
        root.addView(tokenLabel, margins());
        tokenField = new EditText(this);
        tokenField.setSingleLine(true);
        tokenField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(tokenField);

        Button saveButton = new Button(this);
        saveButton.setText("保存设置");
        saveButton.setOnClickListener(v -> saveSettings());
        root.addView(saveButton, margins());

        ScrollView scroll = new ScrollView(this);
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
            runOnUiThread(() -> statusView.setText(shown));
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
}
