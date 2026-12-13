package dev.watchboard.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.io.IOException;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class PassRateHistory extends SQLiteOpenHelper {
    private static PassRateHistory shared;

    static synchronized PassRateHistory get(Context context) {
        if (shared == null) shared = new PassRateHistory(context.getApplicationContext());
        return shared;
    }

    private PassRateHistory(Context context) {
        super(context, BoardConfig.DEMO ? "demo.db" : "pass-rate.db", null, 1);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (id INTEGER PRIMARY KEY, checked_at INTEGER NOT NULL, pass_rate REAL)");
        db.execSQL("CREATE INDEX samples_by_time ON samples (checked_at, id)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    void record(long checkedAt, Double passRate) {
        ContentValues row = new ContentValues(2);
        row.put("checked_at", checkedAt);
        if (passRate == null) row.putNull("pass_rate");
        else row.put("pass_rate", passRate);
        try {
            getWritableDatabase().insertOrThrow("samples", null, row);
        } catch (RuntimeException error) {
            Log.e("RateSampler", "Could not save pass-rate history", error);
        }
    }

    int writeCsv(Writer output) throws IOException {
        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT);
        SQLiteDatabase db = getReadableDatabase();
        long lastId = DatabaseUtils.longForQuery(db, "SELECT COALESCE(MAX(id), 0) FROM samples", null);
        output.write("checked_at,pass_rate_percent,status\r\n");
        int rows = 0;
        try (Cursor cursor = db.rawQuery("SELECT checked_at, pass_rate FROM samples WHERE id <= ? ORDER BY checked_at, id",
                new String[]{Long.toString(lastId)})) {
            while (cursor.moveToNext()) {
                writeRow(output, time, cursor.getLong(0), cursor.isNull(1) ? null : cursor.getDouble(1));
                rows++;
            }
        }
        return rows;
    }

    static void writeRow(Writer output, SimpleDateFormat time, long checkedAt, Double passRate) throws IOException {
        output.write(time.format(new Date(checkedAt)));
        output.write(',');
        if (passRate == null) {
            output.write(",error\r\n");
        } else {
            output.write(Double.toString(passRate));
            output.write(",ok\r\n");
        }
    }
}
