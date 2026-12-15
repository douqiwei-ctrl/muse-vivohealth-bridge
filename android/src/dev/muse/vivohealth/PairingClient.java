package dev.muse.vivohealth;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * One-time pairing: POST {code} to <server>/pair over HTTPS, receive the
 * long-lived ingest token, store it via SettingsStore (Keystore AES/GCM).
 * The 6-digit code is short-lived and single-use on the server side.
 */
final class PairingClient {
    private final SettingsStore settings;

    PairingClient(SettingsStore settings) {
        this.settings = settings;
    }

    /** Returns a human-readable result; never includes the token or code. */
    String pair(String baseUrl, String code) {
        if (baseUrl == null || !baseUrl.startsWith("https://")) {
            return "配对失败：服务器地址必须以 https:// 开头";
        }
        if (code == null || !code.matches("\\d{6}")) {
            return "配对失败：配对码是 6 位数字";
        }
        String url = baseUrl.endsWith("/") ? baseUrl + "pair" : baseUrl + "/pair";
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("code", code);
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(false);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int http = conn.getResponseCode();
            String response = readBody(http >= 400 ? conn.getErrorStream() : conn.getInputStream());
            JSONObject json = null;
            try {
                json = new JSONObject(response);
            } catch (Exception ignored) {
                // Non-JSON response: fall through to HTTP-status message.
            }
            if (http >= 200 && http < 300) {
                String token = json == null ? "" : json.optString("token", "");
                if (token.isEmpty()) return "配对失败：服务器没返回令牌";
                settings.setServerUrl(baseUrl);
                settings.setToken(token);
                return "配对成功，令牌已保存";
            }
            String error = json == null ? "" : json.optString("error", "");
            if (http == 401 || http == 403) {
                return "配对失败：配对码不对或已过期，让 Muse 重新生成一个";
            }
            if (http == 429) {
                return "配对失败：尝试太多次，配对码已失效，让 Muse 重新生成";
            }
            return "配对失败：服务器返回 HTTP " + http
                    + (error.isEmpty() ? "" : "（" + error + "）");
        } catch (Exception e) {
            return "配对失败：网络错误（" + e.getClass().getSimpleName()
                    + "），检查地址和网络后再试";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String readBody(InputStream in) {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null && sb.length() < 8192) {
                sb.append(line);
            }
        } catch (Exception ignored) {
            // Best effort only; caller handles empty body.
        }
        return sb.toString();
    }
}
