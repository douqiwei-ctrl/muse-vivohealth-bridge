package dev.muse.vivohealth;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Server URL in plain prefs; bearer token AES/GCM-encrypted with an Android Keystore key. */
final class SettingsStore {
    private static final String PREFS = "bridge_settings";
    private static final String KEY_URL = "server_url";
    private static final String KEY_TOKEN_ENC = "token_enc";
    private static final String KEY_LAST_UPLOAD = "last_upload";
    private static final String KEY_CACHED_NIGHT_SLEEP = "cached_night_sleep";
    private static final String KEY_CACHED_NIGHT_AT = "cached_night_at_ms";
    private static final String KEY_NEXT_ALARM = "next_alarm_ms";
    private static final String KEY_ALIAS = "muse_vivohealth_token";

    private final SharedPreferences prefs;

    SettingsStore(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    String serverUrl() {
        return prefs.getString(KEY_URL, "");
    }

    void setServerUrl(String url) {
        prefs.edit().putString(KEY_URL, url == null ? "" : url.trim()).apply();
    }

    String lastUpload() {
        return prefs.getString(KEY_LAST_UPLOAD, "从未上传");
    }

    void setLastUpload(String text) {
        prefs.edit().putString(KEY_LAST_UPLOAD, text).apply();
    }

    /**
     * Last full-night sleep record seen (JSON, same shape as the batch
     * "sleep" object). vivo's provider only returns the latest record,
     * so a daytime nap overwrites the night; this cache keeps the night
     * available for upload and display. Null when none cached yet.
     */
    String cachedNightSleep() {
        return prefs.getString(KEY_CACHED_NIGHT_SLEEP, null);
    }

    long cachedNightAtMs() {
        return prefs.getLong(KEY_CACHED_NIGHT_AT, 0);
    }

    void setCachedNightSleep(String json, long cachedAtMs) {
        prefs.edit()
                .putString(KEY_CACHED_NIGHT_SLEEP, json)
                .putLong(KEY_CACHED_NIGHT_AT, cachedAtMs)
                .apply();
    }

    /** Wall-clock time the next hourly alarm is expected; 0 when unknown. */
    long nextAlarmMs() {
        return prefs.getLong(KEY_NEXT_ALARM, 0);
    }

    void setNextAlarmMs(long ms) {
        prefs.edit().putLong(KEY_NEXT_ALARM, ms).apply();
    }

    boolean hasToken() {
        return prefs.contains(KEY_TOKEN_ENC);
    }

    void setToken(String token) throws Exception {
        if (token == null || token.isEmpty()) {
            prefs.edit().remove(KEY_TOKEN_ENC).apply();
            return;
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = cipher.getIV();
        byte[] enc = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
        byte[] joined = new byte[iv.length + enc.length];
        System.arraycopy(iv, 0, joined, 0, iv.length);
        System.arraycopy(enc, 0, joined, iv.length, enc.length);
        prefs.edit()
                .putString(KEY_TOKEN_ENC, Base64.encodeToString(joined, Base64.NO_WRAP))
                .apply();
    }

    /** Returns null when no token stored or decryption fails (never throws to callers). */
    String token() {
        String stored = prefs.getString(KEY_TOKEN_ENC, null);
        if (stored == null) return null;
        try {
            byte[] joined = Base64.decode(stored, Base64.NO_WRAP);
            byte[] iv = new byte[12];
            System.arraycopy(joined, 0, iv, 0, 12);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(joined, 12, joined.length - 12);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }
}
