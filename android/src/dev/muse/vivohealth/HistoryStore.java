package dev.muse.vivohealth;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Local-only history of sync samples ({ts, steps, heart}), one JSON line
 * per sync, capped at the most recent {@link #MAX_ENTRIES} lines.
 * Used for the in-app 24-hour step chart; never uploaded as-is.
 * Missing readings stay null — no fabricated values.
 */
final class HistoryStore {
    static final int MAX_ENTRIES = 500;
    private static final String FILE_NAME = "history.jsonl";

    private final File file;

    HistoryStore(Context context) {
        file = new File(context.getApplicationContext().getFilesDir(), FILE_NAME);
    }

    /** Appends one sample from a batch; silently skips on any I/O error. */
    synchronized void append(JSONObject batch) {
        try {
            JSONObject entry = new JSONObject();
            entry.put("ts", System.currentTimeMillis());
            JSONObject activity = batch.optJSONObject("today_activity");
            if (activity != null && "PASS".equals(activity.optString("status"))
                    && !activity.isNull("steps")) {
                entry.put("steps", (long) activity.optDouble("steps"));
            } else {
                entry.put("steps", JSONObject.NULL);
            }
            JSONObject vitals = batch.optJSONObject("vitals");
            JSONObject heart = vitals == null ? null : vitals.optJSONObject("heart_rate");
            if (heart != null && "PASS".equals(heart.optString("status"))
                    && !heart.isNull("value")) {
                entry.put("heart", heart.optDouble("value"));
            } else {
                entry.put("heart", JSONObject.NULL);
            }
            List<String> lines = readLines();
            lines.add(entry.toString());
            while (lines.size() > MAX_ENTRIES) lines.remove(0);
            try (FileOutputStream out = new FileOutputStream(file)) {
                for (String line : lines) {
                    out.write(line.getBytes(StandardCharsets.UTF_8));
                    out.write('\n');
                }
            }
        } catch (Exception ignored) {
            // History is a nice-to-have; never break sync over it.
        }
    }

    /** All entries, oldest first. Empty when nothing recorded yet. */
    synchronized List<JSONObject> entries() {
        List<JSONObject> out = new ArrayList<>();
        for (String line : readLines()) {
            try {
                out.add(new JSONObject(line));
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /**
     * Step increments bucketed into the last 24 clock hours (oldest first,
     * last bucket = current hour). Each sample's delta vs the previous
     * sample counts toward the sample's hour; a drop (midnight reset)
     * counts the new total itself. Returns null when no step sample
     * exists in the window, so the UI can show a placeholder.
     */
    long[] hourlyStepDeltas(long nowMs) {
        long hourMs = 3600000L;
        long currentHour = nowMs / hourMs;
        long[] buckets = new long[24];
        boolean any = false;
        Long prevSteps = null;
        for (JSONObject entry : entries()) {
            if (entry.isNull("steps")) continue;
            long ts = entry.optLong("ts", 0);
            long steps = entry.optLong("steps", -1);
            if (ts <= 0 || steps < 0) continue;
            if (prevSteps != null) {
                long delta = steps >= prevSteps ? steps - prevSteps : steps;
                long bucket = ts / hourMs - (currentHour - 23);
                if (bucket >= 0 && bucket < 24 && delta > 0) {
                    buckets[(int) bucket] += delta;
                    any = true;
                } else if (bucket >= 0 && bucket < 24) {
                    any = true;
                }
            }
            prevSteps = steps;
        }
        return any ? buckets : null;
    }

    private List<String> readLines() {
        List<String> lines = new ArrayList<>();
        if (!file.exists()) return lines;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) lines.add(line);
            }
        } catch (Exception ignored) {
        }
        return lines;
    }
}
