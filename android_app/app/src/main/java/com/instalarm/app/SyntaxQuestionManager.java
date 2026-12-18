package com.instalarm.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public class SyntaxQuestionManager {

    private static final String TAG = "SyntaxQuestionManager";
    private static final String ASSET_MASTER_JSON = "instaclock_topics_01_to_14_master.json";
    private static final String PREFS_NAME = "alarm_settings";
    private static final String KEY_ENABLED_LANGUAGES = "enabled_coding_languages";

    public static class LanguageOption {
        public final String key;
        public final String label;
        public final int count;

        public LanguageOption(String key, String label, int count) {
            this.key = key;
            this.label = label;
            this.count = count;
        }
    }

    public static class ProgressSummary {
        public int totalEnabledQuestions;
        public int practicedQuestions;
        public int weakQuestions;
        public int pendingSyncCount;
    }

    public static synchronized void ensureQuestionsSeeded(Context context) {
        AlarmDatabase helper = AlarmDatabase.getInstance(context);
        SQLiteDatabase db = helper.getReadableDatabase();
        long count = 0;
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + AlarmDatabase.TABLE_SYNTAX_QUESTIONS, null)) {
            if (c.moveToFirst()) count = c.getLong(0);
        }
        if (count > 0) return;

        try (InputStream is = context.getAssets().open(ASSET_MASTER_JSON);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            JSONObject root = new JSONObject(sb.toString());
            JSONArray arr = root.optJSONArray("questions");
            if (arr != null) {
                upsertQuestionsFromJsonArray(context, arr);
                Log.d(TAG, "Seeded " + arr.length() + " syntax questions from assets.");
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed seeding syntax questions: " + e.getMessage(), e);
        }
    }

    public static synchronized int upsertQuestionsFromJsonArray(Context context, JSONArray arr) {
        if (arr == null || arr.length() == 0) return 0;
        SQLiteDatabase db = AlarmDatabase.getInstance(context).getWritableDatabase();
        int inserted = 0;
        db.beginTransaction();
        try {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String id = obj.optString("id", "").trim();
                String prompt = obj.optString("prompt", "").trim();
                JSONArray opts = obj.optJSONArray("options");
                if (id.isEmpty() || prompt.isEmpty() || opts == null || opts.length() < 4) continue;

                ContentValues cv = new ContentValues();
                cv.put("id", id);
                cv.put("concept_id", obj.optString("concept_id", ""));
                cv.put("language", obj.optString("language", "python").toLowerCase(Locale.US));
                cv.put("language_label", obj.optString("language_label", "Python"));
                cv.put("topic", obj.optString("topic", "arrays"));
                cv.put("difficulty", obj.optString("difficulty", "easy"));
                cv.put("prompt", prompt);
                cv.put("code_context", obj.optString("code_context", ""));
                cv.put("options_json", opts.toString());
                cv.put("correct_index", obj.optInt("correct_index", 0));
                cv.put("explanation", obj.optString("explanation", ""));

                db.insertWithOnConflict(AlarmDatabase.TABLE_SYNTAX_QUESTIONS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                inserted++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return inserted;
    }

    public static List<LanguageOption> getAvailableLanguages(Context context) {
        ensureQuestionsSeeded(context);
        SQLiteDatabase db = AlarmDatabase.getInstance(context).getReadableDatabase();
        List<LanguageOption> list = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT language, language_label, COUNT(*) as cnt FROM " + AlarmDatabase.TABLE_SYNTAX_QUESTIONS
                        + " GROUP BY language ORDER BY language_label ASC", null)) {
            while (c.moveToNext()) {
                list.add(new LanguageOption(
                        c.getString(0),
                        c.getString(1),
                        c.getInt(2)
                ));
            }
        }
        return list;
    }

    public static Set<String> getEnabledLanguages(Context context) {
        ensureQuestionsSeeded(context);
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String saved = prefs.getString(KEY_ENABLED_LANGUAGES, "");
        Set<String> enabled = new LinkedHashSet<>();

        List<LanguageOption> available = getAvailableLanguages(context);
        Set<String> availableKeys = new LinkedHashSet<>();
        for (LanguageOption opt : available) availableKeys.add(opt.key);

        if (!saved.trim().isEmpty()) {
            for (String s : saved.split(",")) {
                String clean = s.trim().toLowerCase(Locale.US);
                if (!clean.isEmpty() && availableKeys.contains(clean)) {
                    enabled.add(clean);
                }
            }
        }

        if (enabled.isEmpty()) {
            enabled.addAll(availableKeys);
        }
        return enabled;
    }

    public static boolean hasCustomLanguagePrefs(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return !prefs.getString(KEY_ENABLED_LANGUAGES, "").trim().isEmpty();
    }

    public static void setEnabledLanguages(Context context, Set<String> langs) {
        if (langs == null || langs.isEmpty()) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_ENABLED_LANGUAGES, TextUtils.join(",", langs)).apply();
    }

    public static List<SyntaxQuestion> pickSessionQuestions(Context context, int count) {
        ensureQuestionsSeeded(context);
        Set<String> enabled = getEnabledLanguages(context);
        String email = BackendSyncManager.getActiveUserKey(context);

        SQLiteDatabase db = AlarmDatabase.getInstance(context).getReadableDatabase();
        Map<String, int[]> countsMap = new HashMap<>();
        Map<String, long[]> timesMap = new HashMap<>();

        try (Cursor sc = db.query(AlarmDatabase.TABLE_SYNTAX_STATS,
                new String[]{"question_id", "times_asked", "times_wrong", "times_correct", "last_asked_at", "last_correct_at"},
                "email = ?", new String[]{email}, null, null, null)) {
            while (sc.moveToNext()) {
                String qId = sc.getString(0);
                countsMap.put(qId, new int[]{sc.getInt(1), sc.getInt(2), sc.getInt(3)});
                timesMap.put(qId, new long[]{sc.getLong(4), sc.getLong(5)});
            }
        }

        List<String> langArgs = new ArrayList<>(enabled);
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < langArgs.size(); i++) {
            if (i > 0) placeholders.append(",");
            placeholders.append("?");
        }

        List<SyntaxQuestion> candidates = new ArrayList<>();
        String sql = "SELECT id, concept_id, language, language_label, topic, difficulty, prompt, code_context, options_json, correct_index, explanation FROM "
                + AlarmDatabase.TABLE_SYNTAX_QUESTIONS
                + (langArgs.isEmpty() ? "" : " WHERE language IN (" + placeholders + ")");

        try (Cursor qc = db.rawQuery(sql, langArgs.toArray(new String[0]))) {
            while (qc.moveToNext()) {
                SyntaxQuestion q = new SyntaxQuestion();
                q.id = qc.getString(0);
                q.conceptId = qc.getString(1);
                q.language = qc.getString(2);
                q.languageLabel = qc.getString(3);
                q.topic = qc.getString(4);
                q.difficulty = qc.getString(5);
                q.prompt = qc.getString(6);
                q.codeContext = qc.getString(7);
                try {
                    JSONArray optsArr = new JSONArray(qc.getString(8));
                    for (int j = 0; j < optsArr.length(); j++) {
                        q.options.add(optsArr.optString(j, ""));
                    }
                } catch (Exception ignored) {}
                q.correctIndex = qc.getInt(9);
                q.explanation = qc.getString(10);

                int[] cArr = countsMap.get(q.id);
                long[] tArr = timesMap.get(q.id);
                if (cArr != null) {
                    q.timesAsked = cArr[0];
                    q.timesWrong = cArr[1];
                    q.timesCorrect = cArr[2];
                }
                if (tArr != null) {
                    q.lastAskedAt = tArr[0];
                    q.lastCorrectAt = tArr[1];
                }
                candidates.add(q);
            }
        }

        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long startOfTodayMs = cal.getTimeInMillis();

        Random rng = new Random();
        Map<String, Double> scores = new HashMap<>(candidates.size());
        for (SyntaxQuestion q : candidates) {
            double wrongRate = (q.timesWrong + 1.0) / (q.timesAsked + 2.0);
            double daysSince = (q.timesAsked == 0 || q.lastAskedAt == 0)
                    ? 30.0
                    : Math.min(Math.max(0.0, (now - q.lastAskedAt) / 86400000.0), 30.0);
            double neverAskedBonus = (q.timesAsked == 0) ? 0.35 : 0.0;
            double sameDayPenalty = (q.lastCorrectAt >= startOfTodayMs) ? -2.0 : 0.0;
            double jitter = rng.nextDouble() * 0.03;
            scores.put(q.id, wrongRate * 0.6 + (daysSince / 30.0) * 0.4 + neverAskedBonus + sameDayPenalty + jitter);
        }

        Collections.sort(candidates, (a, b) -> Double.compare(scores.get(b.id), scores.get(a.id)));
        int limit = Math.min(Math.max(1, count), candidates.size());
        return new ArrayList<>(candidates.subList(0, limit));
    }

    public static void recordAttempt(Context context, String questionId, int chosenIndex, boolean wasCorrect) {
        String email = BackendSyncManager.getActiveUserKey(context);
        long now = System.currentTimeMillis();
        SQLiteDatabase db = AlarmDatabase.getInstance(context).getWritableDatabase();

        db.beginTransaction();
        try {
            ContentValues attemptCv = new ContentValues();
            attemptCv.put("client_attempt_id", UUID.randomUUID().toString());
            attemptCv.put("email", email);
            attemptCv.put("question_id", questionId);
            attemptCv.put("was_correct", wasCorrect ? 1 : 0);
            attemptCv.put("chosen_index", chosenIndex);
            attemptCv.put("answered_at", now);
            attemptCv.put("synced", 0);
            db.insert(AlarmDatabase.TABLE_SYNTAX_ATTEMPTS, null, attemptCv);

            int asked = 0, wrong = 0, correct = 0;
            long lastAsked = 0, lastCorrect = 0;
            try (Cursor c = db.query(AlarmDatabase.TABLE_SYNTAX_STATS,
                    new String[]{"times_asked", "times_wrong", "times_correct", "last_asked_at", "last_correct_at"},
                    "email = ? AND question_id = ?", new String[]{email, questionId}, null, null, null)) {
                if (c.moveToFirst()) {
                    asked = c.getInt(0);
                    wrong = c.getInt(1);
                    correct = c.getInt(2);
                    lastAsked = c.getLong(3);
                    lastCorrect = c.getLong(4);
                }
            }

            ContentValues statCv = new ContentValues();
            statCv.put("email", email);
            statCv.put("question_id", questionId);
            statCv.put("times_asked", asked + 1);
            statCv.put("times_wrong", wrong + (wasCorrect ? 0 : 1));
            statCv.put("times_correct", correct + (wasCorrect ? 1 : 0));
            statCv.put("last_asked_at", Math.max(lastAsked, now));
            statCv.put("last_correct_at", wasCorrect ? Math.max(lastCorrect, now) : lastCorrect);
            db.insertWithOnConflict(AlarmDatabase.TABLE_SYNTAX_STATS, null, statCv, SQLiteDatabase.CONFLICT_REPLACE);

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public static void migrateGuestDataToEmail(Context context, String userEmail) {
        if (userEmail == null || userEmail.trim().isEmpty()) return;
        String cleanEmail = userEmail.trim().toLowerCase(Locale.US);
        SQLiteDatabase db = AlarmDatabase.getInstance(context).getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("email", cleanEmail);
            db.update(AlarmDatabase.TABLE_SYNTAX_ATTEMPTS, cv, "email = ?", new String[]{BackendSyncManager.GUEST_KEY});

            // Copy guest stats only where user doesn't already have higher counts locally
            try (Cursor c = db.query(AlarmDatabase.TABLE_SYNTAX_STATS,
                    null, "email = ?", new String[]{BackendSyncManager.GUEST_KEY}, null, null, null)) {
                while (c.moveToNext()) {
                    String qId = c.getString(c.getColumnIndexOrThrow("question_id"));
                    int asked = c.getInt(c.getColumnIndexOrThrow("times_asked"));
                    int wrong = c.getInt(c.getColumnIndexOrThrow("times_wrong"));
                    int correct = c.getInt(c.getColumnIndexOrThrow("times_correct"));
                    long lastAsked = c.getLong(c.getColumnIndexOrThrow("last_asked_at"));
                    long lastCorrect = c.getLong(c.getColumnIndexOrThrow("last_correct_at"));

                    ContentValues statCv = new ContentValues();
                    statCv.put("email", cleanEmail);
                    statCv.put("question_id", qId);
                    statCv.put("times_asked", asked);
                    statCv.put("times_wrong", wrong);
                    statCv.put("times_correct", correct);
                    statCv.put("last_asked_at", lastAsked);
                    statCv.put("last_correct_at", lastCorrect);
                    db.insertWithOnConflict(AlarmDatabase.TABLE_SYNTAX_STATS, null, statCv, SQLiteDatabase.CONFLICT_IGNORE);
                }
            }
            db.delete(AlarmDatabase.TABLE_SYNTAX_STATS, "email = ?", new String[]{BackendSyncManager.GUEST_KEY});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public static JSONArray getUnsyncedAttemptsJson(Context context, String email) {
        JSONArray arr = new JSONArray();
        SQLiteDatabase db = AlarmDatabase.getInstance(context).getReadableDatabase();
        try (Cursor c = db.query(AlarmDatabase.TABLE_SYNTAX_ATTEMPTS,
                null, "email = ? AND synced = 0", new String[]{email}, null, null, "answered_at ASC")) {
            while (c.moveToNext()) {
                JSONObject obj = new JSONObject();
                obj.put("client_attempt_id", c.getString(c.getColumnIndexOrThrow("client_attempt_id")));
                obj.put("question_id", c.getString(c.getColumnIndexOrThrow("question_id")));
                obj.put("was_correct", c.getInt(c.getColumnIndexOrThrow("was_correct")) == 1);
                obj.put("chosen_index", c.getInt(c.getColumnIndexOrThrow("chosen_index")));
                obj.put("answered_at", c.getLong(c.getColumnIndexOrThrow("answered_at")));
                arr.put(obj);
            }
        } catch (Exception ignored) {}
        return arr;
    }

    public static void applySyncedResponse(Context context, String email, JSONArray syncedIds, JSONArray serverStats) {
        SQLiteDatabase db = AlarmDatabase.getInstance(context).getWritableDatabase();
        db.beginTransaction();
        try {
            if (syncedIds != null) {
                ContentValues syncedCv = new ContentValues();
                syncedCv.put("synced", 1);
                for (int i = 0; i < syncedIds.length(); i++) {
                    String aid = syncedIds.optString(i, "");
                    if (!aid.isEmpty()) {
                        db.update(AlarmDatabase.TABLE_SYNTAX_ATTEMPTS, syncedCv, "client_attempt_id = ?", new String[]{aid});
                    }
                }
            }

            if (serverStats != null) {
                for (int i = 0; i < serverStats.length(); i++) {
                    JSONObject obj = serverStats.optJSONObject(i);
                    if (obj == null) continue;
                    ContentValues cv = new ContentValues();
                    cv.put("email", email);
                    cv.put("question_id", obj.optString("question_id", ""));
                    cv.put("times_asked", obj.optInt("times_asked", 0));
                    cv.put("times_wrong", obj.optInt("times_wrong", 0));
                    cv.put("times_correct", obj.optInt("times_correct", 0));
                    cv.put("last_asked_at", obj.optLong("last_asked_at", 0));
                    cv.put("last_correct_at", obj.optLong("last_correct_at", 0));
                    db.insertWithOnConflict(AlarmDatabase.TABLE_SYNTAX_STATS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public static ProgressSummary getProgressSummary(Context context) {
        ensureQuestionsSeeded(context);
        ProgressSummary summary = new ProgressSummary();
        Set<String> enabled = getEnabledLanguages(context);
        String email = BackendSyncManager.getActiveUserKey(context);
        SQLiteDatabase db = AlarmDatabase.getInstance(context).getReadableDatabase();

        List<String> langArgs = new ArrayList<>(enabled);
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < langArgs.size(); i++) {
            if (i > 0) placeholders.append(",");
            placeholders.append("?");
        }

        if (!langArgs.isEmpty()) {
            try (Cursor c = db.rawQuery(
                    "SELECT COUNT(*) FROM " + AlarmDatabase.TABLE_SYNTAX_QUESTIONS + " WHERE language IN (" + placeholders + ")",
                    langArgs.toArray(new String[0]))) {
                if (c.moveToFirst()) summary.totalEnabledQuestions = c.getInt(0);
            }
        }

        try (Cursor c = db.rawQuery(
                "SELECT COUNT(*), SUM(CASE WHEN times_wrong > 0 THEN 1 ELSE 0 END) FROM " + AlarmDatabase.TABLE_SYNTAX_STATS + " WHERE email = ?",
                new String[]{email})) {
            if (c.moveToFirst()) {
                summary.practicedQuestions = c.getInt(0);
                summary.weakQuestions = c.getInt(1);
            }
        }

        try (Cursor c = db.rawQuery(
                "SELECT COUNT(*) FROM " + AlarmDatabase.TABLE_SYNTAX_ATTEMPTS + " WHERE email = ? AND synced = 0",
                new String[]{email})) {
            if (c.moveToFirst()) summary.pendingSyncCount = c.getInt(0);
        }

        return summary;
    }
}
