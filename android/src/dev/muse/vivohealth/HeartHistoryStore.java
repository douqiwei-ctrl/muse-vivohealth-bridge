package dev.muse.vivohealth;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

/**
 * Local heart-rate samples ({ts_ms, bpm}), one JSON line per sample in
 * app-private storage. vivo's provider exposes only the latest heart
 * reading, so the bridge samples it every 15 minutes and accumulates
 * the curve itself. Samples are deduplicated by source timestamp (the
 * watch may not have produced a newer reading between samples) and
 * pruned to the last {@link #RETENTION_MS}; each hourly batch carries
 * the last 24 hours as "heart_history". A failed or missing reading
 * adds nothing — no fabricated points.
 */
final class HeartHistoryStore {
    static final long RETENTION_MS = 48L * 3600000L;
    static final long UPLOAD_WINDOW_MS = 24L * 3600000L;
    /** Safety cap; 15-minute sampling over 48 h is at most ~192 points. */
    private static final int MAX_ENTRIES = 1000;
    private static final String FILE_NAME = "heart_history.jsonl";

    private final File file;

    HeartHistoryStore(Context context) {
        file = new File(context.getApplicationContext().getFilesDir(), FILE_NAME);
    }

    /**
     * Adds one sample if its timestamp is new; prunes old entries.
     * Silently skips on any error — sampling must never break sync.
     * Returns true when a new point was stored.
     */
    synchronized boolean append(long tsMs, double bpm) {
        if (tsMs <= 0 || !(bpm > 0) || !Double.isFinite(bpm)) return false;
        try {
            TreeMap<Long, Double> points = readPoints();
            if (points.containsKey(tsMs)) return false;
            points.put(tsMs, bpm);
            prune(points, System.currentTimeMillis());
            writePoints(points);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Samples from the last 24 hours, oldest first, as [{ts_ms, bpm}]. */
    synchronized JSONArray last24Hours(long nowMs) {
        JSONArray out = new JSONArray();
        try {
            for (java.util.Map.Entry<Long, Double> e : readPoints().entrySet()) {
                if (e.getKey() < nowMs - UPLOAD_WINDOW_MS) continue;
                JSONObject point = new JSONObject();
                point.put("ts_ms", e.getKey());
                point.put("bpm", e.getValue());
                out.put(point);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void prune(TreeMap<Long, Double> points, long nowMs) {
        long cutoff = nowMs - RETENTION_MS;
        points.keySet().removeIf(ts -> ts < cutoff);
        while (points.size() > MAX_ENTRIES) points.pollFirstEntry();
    }

    private TreeMap<Long, Double> readPoints() {
        TreeMap<Long, Double> points = new TreeMap<>();
        if (!file.exists()) return points;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                try {
                    JSONObject entry = new JSONObject(line);
                    long ts = entry.optLong("ts_ms", 0);
                    double bpm = entry.optDouble("bpm", 0);
                    if (ts > 0 && bpm > 0 && Double.isFinite(bpm)) points.put(ts, bpm);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return points;
    }

    private void writePoints(TreeMap<Long, Double> points) throws Exception {
        List<Long> keys = new ArrayList<>(points.keySet());
        keys.sort(Comparator.naturalOrder());
        try (FileOutputStream out = new FileOutputStream(file)) {
            for (Long ts : keys) {
                JSONObject entry = new JSONObject();
                entry.put("ts_ms", ts);
                entry.put("bpm", points.get(ts));
                out.write(entry.toString().getBytes(StandardCharsets.UTF_8));
                out.write('\n');
            }
        }
    }
}
