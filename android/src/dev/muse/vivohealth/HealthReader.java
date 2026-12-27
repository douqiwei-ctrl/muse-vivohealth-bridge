package dev.muse.vivohealth;

import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

/**
 * Reads vivo健康's local private providers, read-only, by column name.
 * Missing permission/provider/data produces an explicit status and null
 * values — never a cached or fabricated number.
 */
final class HealthReader {
    static final String PERMISSION = "com.vivo.health.widget.permission";
    private static final Uri SLEEP_URI = Uri.parse("content://com.vivo.health.provider/sleep");
    private static final Uri CARE_URI = Uri.parse("content://com.vivo.health.provider.care/healthCare");
    private static final Uri STEP_URI = Uri.parse("content://com.vivo.assistant.step.provider");

    /** A sleep record counts as a full night at >= 3 h of night sleep. */
    static final long NIGHT_MIN_MS = 3L * 3600000L;

    private final Context context;
    private final SettingsStore settings;

    HealthReader(Context context) {
        this.context = context.getApplicationContext();
        this.settings = new SettingsStore(this.context);
    }

    /** True for a PASS sleep record that is a full night, not a nap. */
    static boolean isFullNight(JSONObject sleep) {
        return sleep != null
                && "PASS".equals(sleep.optString("status"))
                && !sleep.isNull("night_sleep_duration_ms")
                && sleep.optLong("night_sleep_duration_ms") >= NIGHT_MIN_MS;
    }

    /** GRANTED / NOT_GRANTED / UNSUPPORTED / ERROR */
    String capability() {
        try {
            boolean providers = context.getPackageManager()
                    .resolveContentProvider("com.vivo.health.provider", 0) != null
                    && context.getPackageManager()
                    .resolveContentProvider("com.vivo.health.provider.care", 0) != null;
            if (!providers) return "UNSUPPORTED";
            boolean granted = context.checkSelfPermission(PERMISSION)
                    == PackageManager.PERMISSION_GRANTED;
            return granted ? "GRANTED" : "NOT_GRANTED";
        } catch (Exception e) {
            return "ERROR";
        }
    }

    /** One upload batch. Sleep/vitals null unless capability is GRANTED and data exists. */
    JSONObject readBatch() throws Exception {
        JSONObject batch = new JSONObject();
        batch.put("batch_id", UUID.randomUUID().toString());
        batch.put("producer", "muse-vivohealth-android");
        batch.put("sent_at", System.currentTimeMillis());
        batch.put("timezone", TimeZone.getDefault().getID());
        String cap = capability();
        batch.put("capability", cap);
        JSONObject sleep = "GRANTED".equals(cap) ? readSleep() : null;
        batch.put("sleep", sleep == null ? JSONObject.NULL : sleep);
        attachCachedNight(batch, sleep);
        JSONObject vitals = "GRANTED".equals(cap) ? readVitals() : null;
        batch.put("vitals", vitals == null ? JSONObject.NULL : vitals);
        if ("GRANTED".equals(cap)) {
            JSONObject exercise = readLatestExercise();
            if (exercise != null) batch.put("latest_exercise", exercise);
        }
        batch.put("today_activity", readTodayActivity());
        attachHeartHistory(batch, vitals);
        return batch;
    }

    /**
     * Full-night cache vs nap overwrite: the sleep provider returns only
     * the latest record, so a daytime nap replaces last night in the
     * provider. When a full night is seen it is cached locally; when the
     * latest record is a nap/short sleep (or unreadable), the cached
     * night rides along as the optional "cached_night_sleep" field
     * (original sleep JSON plus "cached_at_ms") so the server still gets
     * the night record. The plain "sleep" field is never altered.
     */
    private void attachCachedNight(JSONObject batch, JSONObject sleep) {
        try {
            if (isFullNight(sleep)) {
                long end = sleep.optLong("sleep_end_ms", 0);
                String cached = settings.cachedNightSleep();
                long cachedEnd = cached == null ? 0
                        : new JSONObject(cached).optLong("sleep_end_ms", 0);
                // Only a newer night replaces the cache, so cached_at_ms
                // stays the time that night was first seen.
                if (end > cachedEnd) {
                    settings.setCachedNightSleep(sleep.toString(),
                            System.currentTimeMillis());
                }
                return;
            }
            String cached = settings.cachedNightSleep();
            if (cached != null) {
                JSONObject night = new JSONObject(cached);
                night.put("cached_at_ms", settings.cachedNightAtMs());
                batch.put("cached_night_sleep", night);
            }
        } catch (Exception ignored) {
            // Cache is best-effort; a bad cache must not break the batch.
        }
    }

    private Map<String, String> firstRow(Uri uri) throws Exception {
        try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            Map<String, String> row = new HashMap<>();
            for (String column : cursor.getColumnNames()) {
                row.put(column, cursor.getString(cursor.getColumnIndexOrThrow(column)));
            }
            return row;
        }
    }

    /**
     * One heart-rate sample for the local curve: reads only the latest
     * heart value/timestamp and stores it deduplicated by timestamp.
     * Silent no-op unless GRANTED with a real reading.
     */
    void sampleHeart() {
        try {
            if (!"GRANTED".equals(capability())) return;
            Map<String, String> row = firstRow(CARE_URI);
            if (row == null || row.get("MYSELF_DATA") == null) return;
            JSONObject detail = new JSONObject(row.get("MYSELF_DATA"));
            double bpm = detail.optDouble("heartValue", 0);
            long ts = detail.optLong("heartTimeStamp", 0);
            new HeartHistoryStore(context).append(ts, bpm);
        } catch (Exception ignored) {
            // A missed sample is just a gap in the curve.
        }
    }

    /**
     * The batch's current heart reading joins the local samples, then
     * the last 24 hours ride along as optional "heart_history"
     * ([{ts_ms, bpm}], oldest first) so every hourly upload contains
     * the full curve so far. Omitted entirely when no samples exist.
     */
    private void attachHeartHistory(JSONObject batch, JSONObject vitals) {
        try {
            HeartHistoryStore store = new HeartHistoryStore(context);
            JSONObject heart = vitals == null ? null : vitals.optJSONObject("heart_rate");
            if (heart != null && "PASS".equals(heart.optString("status"))) {
                store.append(heart.optLong("source_ts_ms", 0),
                        heart.optDouble("value", 0));
            }
            JSONArray history = store.last24Hours(System.currentTimeMillis());
            if (history.length() > 0) batch.put("heart_history", history);
        } catch (Exception ignored) {
            // Curve is best-effort; never break the batch over it.
        }
    }

    private JSONObject readSleep() {
        try {
            Map<String, String> row = firstRow(SLEEP_URI);
            if (row == null) return statusOnly("NO_DATA");
            JSONObject sleep = new JSONObject();
            sleep.put("status", "PASS");
            putString(sleep, "source_day", row.get("DATE"));
            putLong(sleep, "source_day_start_ms", row.get("TIMESTAMP"));
            putLong(sleep, "sleep_start_ms", row.get("ENTER_TIME"));
            putLong(sleep, "sleep_end_ms", row.get("EXIT_TIME"));
            putLong(sleep, "total_duration_ms", row.get("TOTAL_DURATION"));
            putLong(sleep, "night_sleep_duration_ms", row.get("NIGHT_SLEEP_TOTAL"));
            putLong(sleep, "nap_duration_ms", row.get("NAP_TOTAL"));
            putLong(sleep, "light_sleep_duration_ms", row.get("LIGHT_SLEEP_DURATION"));
            putLong(sleep, "deep_sleep_duration_ms", row.get("DEEP_SLEEP_DURATION"));
            putLong(sleep, "rem_sleep_duration_ms", row.get("REM_SLEEP_DURATION"));
            putLong(sleep, "awake_duration_ms", row.get("AWAKE_SLEEP_DURATION"));
            putLong(sleep, "score", row.get("SCORE"));
            JSONObject stages = new JSONObject();
            stages.put("light", intervals(row.get("LIGHT_SLEEP_LIST")));
            stages.put("deep", intervals(row.get("DEEP_SLEEP_LIST")));
            stages.put("rem", intervals(row.get("REM_SLEEP_LIST")));
            stages.put("awake", intervals(row.get("AWAKE_SLEEP_LIST")));
            sleep.put("stages", stages);
            return sleep;
        } catch (Exception e) {
            return errorOnly(e);
        }
    }

    private JSONObject readVitals() {
        try {
            Map<String, String> row = firstRow(CARE_URI);
            if (row == null || row.get("MYSELF_DATA") == null) return statusOnly("NO_DATA");
            JSONObject detail = new JSONObject(row.get("MYSELF_DATA"));
            JSONObject vitals = new JSONObject();
            vitals.put("heart_rate", vital(detail, "heartValue", "heartTimeStamp", "bpm"));
            vitals.put("spo2", vital(detail, "saO2Value", "saO2TimeStamp", "%"));
            vitals.put("stress", vital(detail, "pressureValue", "pressureTimeStamp", "score"));
            boolean any = vitals.getJSONObject("heart_rate").optString("status").equals("PASS")
                    || vitals.getJSONObject("spo2").optString("status").equals("PASS")
                    || vitals.getJSONObject("stress").optString("status").equals("PASS");
            vitals.put("status", any ? "PASS" : "NO_DATA");
            return vitals;
        } catch (Exception e) {
            return errorOnly(e);
        }
    }

    /** A vital is real only with a positive value AND its own positive source timestamp. */
    private JSONObject vital(JSONObject detail, String valueKey, String tsKey, String unit)
            throws Exception {
        JSONObject out = new JSONObject();
        out.put("unit", unit);
        double value = detail.optDouble(valueKey, 0);
        long ts = detail.optLong(tsKey, 0);
        if (value > 0 && ts > 0 && Double.isFinite(value)) {
            out.put("status", "PASS");
            out.put("value", value);
            out.put("source_ts_ms", ts);
        } else {
            out.put("status", "NO_DATA");
            out.put("value", JSONObject.NULL);
            out.put("source_ts_ms", JSONObject.NULL);
        }
        return out;
    }


    /**
     * Latest exercise record from MYSELF_DATA exercise* fields (probe-
     * confirmed keys). Semantics of type/value/unit codes are not
     * documented, so raw codes pass through unlabelled; nothing is
     * guessed. PASS needs a positive source timestamp plus a positive
     * value or cost time; older than 24 h is flagged expired, not hidden.
     */
    private JSONObject readLatestExercise() {
        try {
            Map<String, String> row = firstRow(CARE_URI);
            if (row == null || row.get("MYSELF_DATA") == null) return statusOnly("NO_DATA");
            JSONObject d = new JSONObject(row.get("MYSELF_DATA"));
            JSONObject out = new JSONObject();
            long ts = d.optLong("exerciseTimeStamp", 0);
            double value = d.optDouble("exerciseValue", 0);
            long cost = d.optLong("exerciseCostTime", 0);
            boolean pass = ts > 0 && (value > 0 || cost > 0);
            out.put("status", pass ? "PASS" : "NO_DATA");
            out.put("source_ts_ms", ts > 0 ? ts : JSONObject.NULL);
            out.put("expired", ts > 0
                    && System.currentTimeMillis() - ts > 24L * 3600000L);
            putRawNumber(out, "type_code", d, "exerciseType");
            putRawNumber(out, "value", d, "exerciseValue");
            putRawNumber(out, "calorie", d, "exerciseCalorie");
            putRawNumber(out, "cost_time", d, "exerciseCostTime");
            putRawNumber(out, "cycle_num", d, "exerciseCycleNum");
            putRawNumber(out, "main_unit_code", d, "sportRecordMainUnit");
            return out;
        } catch (Exception e) {
            return errorOnly(e);
        }
    }

    /** Raw provider number or null; absent/invalid stays null, never 0-filled. */
    private void putRawNumber(JSONObject out, String field, JSONObject detail, String key)
            throws Exception {
        Object v = detail.opt(key);
        if (v instanceof Number && Double.isFinite(((Number) v).doubleValue())) {
            out.put(field, v);
        } else {
            out.put(field, JSONObject.NULL);
        }
    }

    /**
     * Secondary: today steps/distance/calories. Result Bundle shape is not
     * fully documented, so read defensively and report status; never guess.
     * extras ignore=true keeps this a read (no caller values enter vivo's setter branch).
     */
    private JSONObject readTodayActivity() {
        try {
            Bundle extras = new Bundle();
            extras.putBoolean("ignore", true);
            Bundle result = context.getContentResolver()
                    .call(STEP_URI, "updateTodaySportAIDLBean", null, extras);
            if (result == null) return statusOnly("NO_DATA");
            JSONObject out = new JSONObject();
            boolean any = false;
            any |= putBundleNumber(out, "steps", result, "step", "steps", "stepCount");
            any |= putBundleNumber(out, "distance_m", result, "distance", "distanceM");
            any |= putBundleNumber(out, "calories_kcal", result, "calorie", "calories", "kcal");
            out.put("status", any ? "PASS" : "NO_DATA");
            return out;
        } catch (Exception e) {
            return errorOnly(e);
        }
    }

    private boolean putBundleNumber(JSONObject out, String field, Bundle bundle, String... keys)
            throws Exception {
        for (String key : keys) {
            Object v = bundle.get(key);
            if (v instanceof Number) {
                out.put(field, ((Number) v).doubleValue());
                return true;
            }
        }
        out.put(field, JSONObject.NULL);
        return false;
    }

    private JSONArray intervals(String raw) throws Exception {
        JSONArray out = new JSONArray();
        if (raw == null || raw.isEmpty()) return out;
        JSONArray parsed = new JSONArray(raw);
        for (int i = 0; i < parsed.length(); i++) {
            JSONObject item = parsed.optJSONObject(i);
            if (item == null) continue;
            long start = item.optLong("enterTime", 0);
            long end = item.optLong("exitTime", 0);
            if (start > 0 && end >= start) {
                JSONObject interval = new JSONObject();
                interval.put("start_ms", start);
                interval.put("end_ms", end);
                out.put(interval);
            }
        }
        return out;
    }

    private void putString(JSONObject obj, String field, String value) throws Exception {
        obj.put(field, value == null || value.isEmpty() ? JSONObject.NULL : value);
    }

    private void putLong(JSONObject obj, String field, String raw) throws Exception {
        if (raw == null) {
            obj.put(field, JSONObject.NULL);
            return;
        }
        try {
            obj.put(field, Long.parseLong(raw.trim()));
        } catch (NumberFormatException e) {
            obj.put(field, JSONObject.NULL);
        }
    }

    private JSONObject statusOnly(String status) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("status", status);
        } catch (Exception ignored) {
        }
        return obj;
    }

    private JSONObject errorOnly(Exception e) {
        JSONObject obj = statusOnly("ERROR");
        try {
            obj.put("error", e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
        } catch (Exception ignored) {
        }
        return obj;
    }
}
