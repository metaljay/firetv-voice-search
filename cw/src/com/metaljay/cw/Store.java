package com.metaljay.cw;

import java.util.List;
import java.util.Map;

/** The home screen app's saved objects, as far as Continue Watching needs. The real one is SqlStore (Android); tests use a fake. */
public interface Store {

    /** One saved object. */
    final class Record {
        public long id;
        public String profileId;
        public String locale;
        public String ref;
        public String type;
        public long expiration;
        public byte[] data;
    }

    /** table name → its column names, for the tables that matter. */
    Map<String, List<String>> schema() throws Exception;

    /** The saved objects of type channel@2 that carry the tag "cw/home". */
    List<Record> continueRows() throws Exception;

    /** Ids of every saved object whose reference is one of ours. */
    List<Long> ourRecordIds() throws Exception;

    /**
     * One transaction: save (insert or replace) the given records, replace the row's data, delete
     * the listed records. Everything or nothing.
     */
    void write(List<Record> upserts, long rowId, byte[] rowData, List<Long> deleteIds) throws Exception;

    /** Takes the row's tag entry out, so Amazon's own "row changed" signal can't delete the row we just wrote. */
    void untag(long rowId) throws Exception;

    /** Puts the tag entry back, so Amazon's own refreshes keep finding the row. */
    void retag(long rowId) throws Exception;
}
