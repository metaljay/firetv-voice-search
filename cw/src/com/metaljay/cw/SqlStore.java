package com.metaljay.cw;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The home screen app's saved objects (databases/mbcache.db), opened the way the app opens them
 * (write-ahead logging), so it can be used while the app runs. Android only; the logic that
 * decides what to write is in {@link Engine} and is tested on the Mac.
 */
final class SqlStore implements Store {

    private final SQLiteDatabase db;

    SqlStore(String path) {
        db = SQLiteDatabase.openDatabase(path, null,
                SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }

    void close() { db.close(); }

    @Override
    public Map<String, List<String>> schema() {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        for (String t : new String[] {"cache", "cache_tag"}) {
            Cursor c = db.rawQuery("PRAGMA table_info(" + t + ")", null);
            try {
                List<String> cols = new ArrayList<String>();
                while (c.moveToNext()) cols.add(c.getString(c.getColumnIndex("name")));
                if (!cols.isEmpty()) out.put(t, cols);
            } finally {
                c.close();
            }
        }
        return out;
    }

    @Override
    public List<Record> continueRows() {
        // DISTINCT: a doubled tag entry must not make one row look like two
        return rows("SELECT DISTINCT c._id, c.profileId, c.locale, c.ref, c.type, c.expiration, c.data FROM cache c "
                + "JOIN cache_tag t ON t.cache_id = c._id WHERE t.tag = ? AND c.type = ?",
                new String[] {RowWriter.ROW_TAG, RowWriter.TYPE_ROW});
    }

    @Override
    public List<Record> channelRows() {
        return rows("SELECT c._id, c.profileId, c.locale, c.ref, c.type, c.expiration, c.data FROM cache c WHERE c.type = ?",
                new String[] {RowWriter.TYPE_ROW});
    }

    private List<Record> rows(String sql, String[] args) {
        Cursor c = db.rawQuery(sql, args);
        try {
            List<Record> out = new ArrayList<Record>();
            while (c.moveToNext()) {
                Record r = new Record();
                r.id = c.getLong(0);
                r.profileId = c.getString(1);
                r.locale = c.getString(2);
                r.ref = c.getString(3);
                r.type = c.getString(4);
                r.expiration = c.getLong(5);
                r.data = c.getBlob(6);
                out.add(r);
            }
            return out;
        } finally {
            c.close();
        }
    }

    @Override
    public List<Long> ourRecordIds() {
        Cursor c = db.rawQuery("SELECT _id FROM cache WHERE instr(ref, ?) > 0", new String[] {RowWriter.MARK});
        try {
            List<Long> out = new ArrayList<Long>();
            while (c.moveToNext()) out.add(Long.valueOf(c.getLong(0)));
            return out;
        } finally {
            c.close();
        }
    }

    @Override
    public void write(List<Record> upserts, long rowId, byte[] expectedRowData, byte[] rowData, List<Long> deleteIds) {
        db.beginTransaction();
        try {
            // Read inside the transaction: the row must still be what the new row was built from
            Cursor rc = db.rawQuery("SELECT data FROM cache WHERE _id = ?", new String[] {String.valueOf(rowId)});
            try {
                if (!rc.moveToFirst() || !java.util.Arrays.equals(rc.getBlob(0), expectedRowData)) {
                    throw new IllegalStateException("the row changed while it was being updated");
                }
            } finally {
                rc.close();
            }
            // Never overwrite a record that isn't ours: the id is a hash and could meet one of Amazon's
            for (Record r : upserts) {
                Cursor oc = db.rawQuery("SELECT ref FROM cache WHERE _id = ?", new String[] {String.valueOf(r.id)});
                try {
                    if (oc.moveToFirst()) {
                        String ref = oc.getString(0);
                        if (ref == null || !ref.contains(RowWriter.MARK)) throw new IllegalStateException("a saved record that isn't ours has the same id");
                    }
                } finally {
                    oc.close();
                }
            }
            SQLiteStatement ins = db.compileStatement("INSERT OR REPLACE INTO cache"
                    + "(_id, expiration, profileId, locale, ref, type, data, usedTimestamp) VALUES (?, ?, ?, ?, ?, ?, ?, 0)");
            try {
                for (Record r : upserts) {
                    ins.clearBindings();
                    ins.bindLong(1, r.id);
                    ins.bindLong(2, r.expiration);
                    ins.bindString(3, r.profileId);
                    ins.bindString(4, r.locale);
                    ins.bindString(5, r.ref);
                    ins.bindString(6, r.type);
                    ins.bindBlob(7, r.data);
                    ins.executeInsert();
                }
            } finally {
                ins.close();
            }
            SQLiteStatement upd = db.compileStatement("UPDATE cache SET data = ? WHERE _id = ?");
            try {
                upd.bindBlob(1, rowData);
                upd.bindLong(2, rowId);
                if (upd.executeUpdateDelete() != 1) throw new IllegalStateException("the row wasn't updated");
            } finally {
                upd.close();
            }
            for (Long id : deleteIds) db.execSQL("DELETE FROM cache WHERE _id = ? AND instr(ref, ?) > 0", new Object[] {id, RowWriter.MARK});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    @Override
    public void untag(long rowId) {
        db.execSQL("DELETE FROM cache_tag WHERE cache_id = ? AND tag = ?", new Object[] {Long.valueOf(rowId), RowWriter.ROW_TAG});
    }

    @Override
    public void retag(long rowId) {
        db.execSQL("INSERT INTO cache_tag(cache_id, tag) SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM cache_tag WHERE cache_id = ? AND tag = ?)",
                new Object[] {Long.valueOf(rowId), RowWriter.ROW_TAG, Long.valueOf(rowId), RowWriter.ROW_TAG});
    }
}
