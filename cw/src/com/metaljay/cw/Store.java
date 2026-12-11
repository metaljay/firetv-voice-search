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

    /** Every saved object of type channel@2, tagged or not (to find our row if its tag went missing). */
    List<Record> channelRows() throws Exception;

    /** Ids of every saved object whose reference is one of ours. */
    List<Long> ourRecordIds() throws Exception;

    /**
     * One transaction: save the given records, replace the row's data, delete the listed records.
     * Everything or nothing. Inside the transaction it first checks that (a) the row still holds
     * {@code expectedRowData}, the bytes the new row was built from, and (b) no record with one of
     * the new ids exists that isn't ours (our references all contain RowWriter.MARK); if either
     * fails it throws and writes nothing.
     */
    void write(List<Record> upserts, long rowId, byte[] expectedRowData, byte[] rowData, List<Long> deleteIds) throws Exception;

    /** Takes the row's tag entry out, so Amazon's own "row changed" signal can't delete the row we just wrote. */
    void untag(long rowId) throws Exception;

    /** Puts the tag entry back (once: it does nothing if the row already has it), so Amazon's own refreshes keep finding the row. */
    void retag(long rowId) throws Exception;
}
