// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.browser.BrowserByIndexedVideos;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.CursorWrapper;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.BaseColumns;

import com.archos.mediacenter.video.browser.filebrowsing.FolderShuffle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The videos of a loaded cursor in the order to show: the sort order of the query, or the order of a
 * shuffle. A shuffled order is a copy of the rows in memory, as moving at random through a database
 * cursor refills its window (runs the query again) for almost every row. The source cursor stays open
 * along with it, so that the loader watching it still reloads the page when the library changes.
 */
public class ShuffledCursor extends CursorWrapper {

    private final Cursor mSource;
    private final List<String> mKeys;

    private ShuffledCursor(Cursor shown, Cursor source, List<String> keys) {
        super(shown);
        mSource = source;
        mKeys = Collections.unmodifiableList(keys);
    }

    /**
     * Reads the whole cursor: to be called by the loader, not on the main thread.
     * @return the cursor in the order of the shuffle, along with its keys in the sort order
     */
    public static Cursor arrange(Cursor source, FolderShuffle shuffle) {
        if (source == null || source.isClosed()) return source;
        try {
            List<String> keys = new ArrayList<>(source.getCount());
            int idColumn = source.getColumnIndex(BaseColumns._ID);
            for (boolean more = source.moveToFirst(); more; more = source.moveToNext())
                keys.add(String.valueOf(source.getLong(idColumn)));
            int[] order = shuffle.order(keys);
            if (!shuffle.isShuffled()) {
                source.moveToPosition(-1);
                return new ShuffledCursor(source, source, keys);
            }
            return new ShuffledCursor(copy(source, order), source, keys);
        } catch (RuntimeException e) {
            source.close();
            throw e;
        }
    }

    /**
     * @return the rows of cursor in memory, row i being the row order[i] of cursor. The cursor is
     * read from first to last: reading it in the shuffled order would refill its window for almost
     * every row, as on screen.
     */
    private static Cursor copy(Cursor cursor, int[] order) {
        int columns = cursor.getColumnCount();
        Object[][] rows = new Object[order.length][];
        int position = 0;
        for (boolean more = cursor.moveToFirst(); more && position < rows.length; more = cursor.moveToNext()) {
            Object[] row = new Object[columns];
            for (int i = 0; i < columns; i++) {
                switch (cursor.getType(i)) {
                    case Cursor.FIELD_TYPE_NULL: row[i] = null; break;
                    case Cursor.FIELD_TYPE_INTEGER: row[i] = cursor.getLong(i); break;
                    case Cursor.FIELD_TYPE_FLOAT: row[i] = cursor.getDouble(i); break;
                    case Cursor.FIELD_TYPE_BLOB: row[i] = cursor.getBlob(i); break;
                    default: row[i] = cursor.getString(i);
                }
            }
            rows[position++] = row;
        }
        cursor.moveToPosition(-1);
        MatrixCursor copy = new MatrixCursor(cursor.getColumnNames(), order.length);
        for (int source : order) copy.addRow(rows[source]);
        return copy;
    }

    /** @return the _id of the videos, in the sort order */
    public List<String> getKeys() {
        return mKeys;
    }

    @Override
    public void close() {
        super.close();
        if (getWrappedCursor() != mSource) mSource.close();
    }

    @Override
    public void registerContentObserver(ContentObserver observer) {
        mSource.registerContentObserver(observer);
    }

    @Override
    public void unregisterContentObserver(ContentObserver observer) {
        mSource.unregisterContentObserver(observer);
    }

    @Override
    public void setNotificationUri(ContentResolver cr, Uri uri) {
        mSource.setNotificationUri(cr, uri);
    }

    @Override
    public Uri getNotificationUri() {
        return mSource.getNotificationUri();
    }
}
