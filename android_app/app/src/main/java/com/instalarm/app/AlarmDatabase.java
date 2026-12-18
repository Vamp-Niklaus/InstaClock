package com.instalarm.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class AlarmDatabase extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "alarms.db";
    private static final int DATABASE_VERSION = 4;

    public static final String TABLE_ALARMS = "alarms";
    public static final String TABLE_SYNTAX_QUESTIONS = "syntax_questions";
    public static final String TABLE_SYNTAX_STATS = "syntax_stats";
    public static final String TABLE_SYNTAX_ATTEMPTS = "syntax_attempts";
    public static final String COLUMN_ID = "id";
    public static final String COLUMN_HOUR = "hour";
    public static final String COLUMN_MINUTE = "minute";
    public static final String COLUMN_IS_ENABLED = "is_enabled";
    public static final String COLUMN_DAYS = "days";
    public static final String COLUMN_LABEL = "label";
    public static final String COLUMN_DISMISS_TASK = "dismiss_task";
    public static final String COLUMN_VIBRATE = "vibrate";
    public static final String COLUMN_SOUND_URI = "sound_uri";
    public static final String COLUMN_SOUND_NAME = "sound_name";
    public static final String COLUMN_SNOOZE_DURATION = "snooze_duration";

    private static AlarmDatabase instance;

    public static synchronized AlarmDatabase getInstance(Context context) {
        if (instance == null) {
            instance = new AlarmDatabase(context.getApplicationContext());
        }
        return instance;
    }

    private AlarmDatabase(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String createTable = "CREATE TABLE " + TABLE_ALARMS + " ("
                + COLUMN_ID + " INTEGER PRIMARY KEY, "
                + COLUMN_HOUR + " INTEGER NOT NULL, "
                + COLUMN_MINUTE + " INTEGER NOT NULL, "
                + COLUMN_IS_ENABLED + " INTEGER NOT NULL DEFAULT 1, "
                + COLUMN_DAYS + " TEXT NOT NULL, "
                + COLUMN_LABEL + " TEXT, "
                + COLUMN_DISMISS_TASK + " TEXT NOT NULL DEFAULT 'none', "
                + COLUMN_VIBRATE + " INTEGER NOT NULL DEFAULT 1, "
                + COLUMN_SOUND_URI + " TEXT, "
                + COLUMN_SOUND_NAME + " TEXT, "
                + COLUMN_SNOOZE_DURATION + " INTEGER NOT NULL DEFAULT 5"
                + ")";
        db.execSQL(createTable);
        createSyntaxTables(db);
    }

    private void createSyntaxTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SYNTAX_QUESTIONS + " ("
                + "id TEXT PRIMARY KEY, "
                + "concept_id TEXT, "
                + "language TEXT NOT NULL, "
                + "language_label TEXT NOT NULL, "
                + "topic TEXT NOT NULL, "
                + "difficulty TEXT NOT NULL DEFAULT 'easy', "
                + "prompt TEXT NOT NULL, "
                + "code_context TEXT, "
                + "options_json TEXT NOT NULL, "
                + "correct_index INTEGER NOT NULL DEFAULT 0, "
                + "explanation TEXT"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SYNTAX_STATS + " ("
                + "email TEXT NOT NULL, "
                + "question_id TEXT NOT NULL, "
                + "times_asked INTEGER NOT NULL DEFAULT 0, "
                + "times_wrong INTEGER NOT NULL DEFAULT 0, "
                + "times_correct INTEGER NOT NULL DEFAULT 0, "
                + "last_asked_at INTEGER NOT NULL DEFAULT 0, "
                + "last_correct_at INTEGER NOT NULL DEFAULT 0, "
                + "PRIMARY KEY (email, question_id)"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SYNTAX_ATTEMPTS + " ("
                + "client_attempt_id TEXT PRIMARY KEY, "
                + "email TEXT NOT NULL, "
                + "question_id TEXT NOT NULL, "
                + "was_correct INTEGER NOT NULL, "
                + "chosen_index INTEGER NOT NULL DEFAULT -1, "
                + "answered_at INTEGER NOT NULL, "
                + "synced INTEGER NOT NULL DEFAULT 0"
                + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 3) {
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_ALARMS);
            onCreate(db);
        } else if (oldVersion < 4) {
            createSyntaxTables(db);
        }
    }

    public long insertAlarm(AlarmModel alarm) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COLUMN_ID, alarm.getId());
        values.put(COLUMN_HOUR, alarm.getHour());
        values.put(COLUMN_MINUTE, alarm.getMinute());
        values.put(COLUMN_IS_ENABLED, alarm.isEnabled() ? 1 : 0);
        values.put(COLUMN_DAYS, alarm.getDays());
        values.put(COLUMN_LABEL, alarm.getLabel());
        values.put(COLUMN_DISMISS_TASK, alarm.getDismissTask());
        values.put(COLUMN_VIBRATE, alarm.isVibrate() ? 1 : 0);
        values.put(COLUMN_SOUND_URI, alarm.getSoundUri());
        values.put(COLUMN_SOUND_NAME, alarm.getSoundName());
        values.put(COLUMN_SNOOZE_DURATION, alarm.getSnoozeDuration());

        return db.insertWithOnConflict(TABLE_ALARMS, null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public int updateAlarm(AlarmModel alarm) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COLUMN_HOUR, alarm.getHour());
        values.put(COLUMN_MINUTE, alarm.getMinute());
        values.put(COLUMN_IS_ENABLED, alarm.isEnabled() ? 1 : 0);
        values.put(COLUMN_DAYS, alarm.getDays());
        values.put(COLUMN_LABEL, alarm.getLabel());
        values.put(COLUMN_DISMISS_TASK, alarm.getDismissTask());
        values.put(COLUMN_VIBRATE, alarm.isVibrate() ? 1 : 0);
        values.put(COLUMN_SOUND_URI, alarm.getSoundUri());
        values.put(COLUMN_SOUND_NAME, alarm.getSoundName());
        values.put(COLUMN_SNOOZE_DURATION, alarm.getSnoozeDuration());

        return db.update(TABLE_ALARMS, values, COLUMN_ID + " = ?", new String[]{String.valueOf(alarm.getId())});
    }

    public int deleteAlarm(long id) {
        SQLiteDatabase db = this.getWritableDatabase();
        return db.delete(TABLE_ALARMS, COLUMN_ID + " = ?", new String[]{String.valueOf(id)});
    }

    public List<AlarmModel> getAllAlarms() {
        List<AlarmModel> alarms = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.query(TABLE_ALARMS, null, null, null, null, null, COLUMN_HOUR + " ASC, " + COLUMN_MINUTE + " ASC");

        if (cursor != null && cursor.moveToFirst()) {
            do {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_ID));
                int hour = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_HOUR));
                int minute = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_MINUTE));
                boolean isEnabled = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_IS_ENABLED)) == 1;
                String days = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DAYS));
                String label = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_LABEL));
                String dismissTask = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DISMISS_TASK));
                boolean vibrate = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_VIBRATE)) == 1;
                String soundUri = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_SOUND_URI));
                String soundName = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_SOUND_NAME));
                int snoozeDuration = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_SNOOZE_DURATION));

                AlarmModel alarm = new AlarmModel(id, hour, minute, isEnabled, days, label,
                        dismissTask, vibrate, soundUri, soundName, snoozeDuration);
                alarms.add(alarm);
            } while (cursor.moveToNext());
            cursor.close();
        }
        return alarms;
    }

    public AlarmModel getAlarmById(long id) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.query(TABLE_ALARMS, null, COLUMN_ID + " = ?", new String[]{String.valueOf(id)}, null, null, null);
        AlarmModel alarm = null;

        if (cursor != null && cursor.moveToFirst()) {
            int hour = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_HOUR));
            int minute = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_MINUTE));
            boolean isEnabled = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_IS_ENABLED)) == 1;
            String days = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DAYS));
            String label = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_LABEL));
            String dismissTask = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DISMISS_TASK));
            boolean vibrate = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_VIBRATE)) == 1;
            String soundUri = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_SOUND_URI));
            String soundName = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_SOUND_NAME));
            int snoozeDuration = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_SNOOZE_DURATION));

            alarm = new AlarmModel(id, hour, minute, isEnabled, days, label,
                    dismissTask, vibrate, soundUri, soundName, snoozeDuration);
            cursor.close();
        }
        return alarm;
    }
}
