package dev.muse.vivohealth;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/**
 * File-backed retry queue in app-private storage. A batch file is deleted
 * only after the server answers 2xx. HTTPS only; redirects not followed.
 */
final class Uploader {
    private final Context context;
    private final SettingsStore settings;

    Uploader(Context context) {
        this.context = context.getApplicationContext();
        this.settings = new SettingsStore(this.context);
    }

    private File queueDir() {
        File dir = new File(context.getFilesDir(), "queue");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    int queueSize() {
        File[] files = queueDir().listFiles((d, name) -> name.endsWith(".json"));
        return files == null ? 0 : files.length;
    }

    void enqueue(JSONObject batch) throws Exception {
        String name = batch.getString("batch_id") + ".json";
        try (FileOutputStream out = new FileOutputStream(new File(queueDir(), name))) {
            out.write(batch.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Reads fresh data, queues it, then tries to drain the queue. Returns a human summary. */
    String syncNow() {
        String summary;
        try {
            JSONObject batch = new HealthReader(context).readBatch();
            new HistoryStore(context).append(batch);
            enqueue(batch);
            summary = drain();
        } catch (Exception e) {
            summary = "失败：" + e.getClass().getSimpleName() + " " + e.getMessage();
        }
        settings.setLastUpload(timestamp() + " " + summary);
        return summary;
    }

    String drain() {
        String baseUrl = settings.serverUrl();
        if (baseUrl.isEmpty()) return "未设置服务器地址，已本地排队 " + queueSize() + " 批";
        if (!baseUrl.startsWith("https://")) return "服务器地址必须是 https://，已拒绝上传";
        String token = settings.token();
        if (token == null || token.isEmpty()) return "未设置上传令牌，已本地排队 " + queueSize() + " 批";

        File[] files = queueDir().listFiles((d, name) -> name.endsWith(".json"));
        if (files == null || files.length == 0) return "队列为空";
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));

        int sent = 0;
        for (File file : files) {
            try {
                int code = post(baseUrl, token, readAll(file));
                if (code >= 200 && code < 300) {
                    if (file.delete()) sent++;
                } else {
                    return "服务器返回 HTTP " + code + "，已发送 " + sent + " 批，剩余 " + queueSize() + " 批";
                }
            } catch (Exception e) {
                return "网络失败（" + e.getClass().getSimpleName() + "），已发送 " + sent
                        + " 批，剩余 " + queueSize() + " 批，稍后自动重试";
            }
        }
        return "成功发送 " + sent + " 批";
    }

    private int post(String baseUrl, String token, byte[] body) throws Exception {
        String url = baseUrl.endsWith("/") ? baseUrl + "v1/health/batches"
                : baseUrl + "/v1/health/batches";
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(false);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Authorization", "Bearer " + token);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(body);
        }
        int code = conn.getResponseCode();
        conn.disconnect();
        return code;
    }

    private byte[] readAll(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[(int) file.length()];
            int offset = 0;
            int n;
            while ((n = in.read(buffer, offset, buffer.length - offset)) > 0) {
                offset += n;
            }
            return buffer;
        }
    }

    static String timestamp() {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date());
    }
}
