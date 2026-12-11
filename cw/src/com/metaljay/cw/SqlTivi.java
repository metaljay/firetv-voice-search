package com.metaljay.cw;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TiviMate's database, opened read only and only when the first question is asked. It runs nothing
 * but the fixed statements in {@link TiviMateReader} (anything else is refused). Android only; what
 * is asked and what is made of the answer is in TiviMateReader, tested on the Mac.
 */
final class SqlTivi implements TiviMateReader.Db {

    private final String path;
    private SQLiteDatabase db;

    SqlTivi(String path) { this.path = path; }

    @Override
    public List<Map<String, Object>> query(String sql, String[] args) {
        if (!TiviMateReader.allowed(sql)) throw new IllegalArgumentException("statement not allowed");
        if (db == null) {
            db = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        }
        Cursor c = db.rawQuery(sql, args.length == 0 ? null : args);
        try {
            List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
            while (c.moveToNext()) {
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                for (int i = 0; i < c.getColumnCount(); i++) {
                    Object v;
                    switch (c.getType(i)) {
                        case Cursor.FIELD_TYPE_INTEGER: v = Long.valueOf(c.getLong(i)); break;
                        case Cursor.FIELD_TYPE_FLOAT: v = Double.valueOf(c.getDouble(i)); break;
                        case Cursor.FIELD_TYPE_STRING: v = c.getString(i); break;
                        default: v = null;
                    }
                    row.put(c.getColumnName(i), v);
                }
                out.add(row);
            }
            return out;
        } finally {
            c.close();
        }
    }

    void close() {
        if (db != null) db.close();
    }
}
