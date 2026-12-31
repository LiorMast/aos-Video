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

import android.database.ContentObserver;
import android.database.Cursor;
import android.database.CursorWrapper;
import android.database.MatrixCursor;
import android.provider.BaseColumns;

import com.archos.mediacenter.video.browser.filebrowsing.FolderShuffle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 30)
public class ShuffledCursorTest {

    private static Cursor videos(int n) {
        MatrixCursor cursor = new MatrixCursor(new String[]{BaseColumns._ID});
        for (int i = 0; i < n; i++) cursor.addRow(new Object[]{100L + i});
        return cursor;
    }

    private static List<Long> ids(Cursor cursor) {
        List<Long> ids = new ArrayList<>();
        for (boolean more = cursor.moveToFirst(); more; more = cursor.moveToNext()) ids.add(cursor.getLong(0));
        return ids;
    }

    /** Counts the moves through a cursor, as each random move refills the window of a database cursor */
    private static final class CountingCursor extends CursorWrapper {
        int moves;
        // moves to a row other than the next one (or back before the first)
        int jumps;
        boolean observed;

        CountingCursor(Cursor cursor) {
            super(cursor);
        }

        @Override
        public boolean moveToPosition(int position) {
            moves++;
            if (position >= 0 && position != getPosition() + 1) jumps++;
            return super.moveToPosition(position);
        }

        @Override
        public boolean moveToFirst() {
            moves++;
            return super.moveToFirst();
        }

        @Override
        public boolean moveToNext() {
            moves++;
            return super.moveToNext();
        }

        @Override
        public void registerContentObserver(ContentObserver observer) {
            observed = true;
            super.registerContentObserver(observer);
        }
    }

    private static FolderShuffle shuffled(int n, long seed) {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < n; i++) keys.add(String.valueOf(100L + i));
        FolderShuffle shuffle = new FolderShuffle();
        shuffle.order(keys);
        shuffle.shuffle(new Random(seed), 0);
        return shuffle;
    }

    @Test
    public void sortOrderKeepsTheRowsAndGivesTheKeys() {
        Cursor cursor = ShuffledCursor.arrange(videos(5), null, new FolderShuffle());
        assertEquals(java.util.Arrays.asList(100L, 101L, 102L, 103L, 104L), ids(cursor));
        assertEquals(java.util.Arrays.asList("100", "101", "102", "103", "104"), ((ShuffledCursor) cursor).getKeys());
    }

    @Test
    public void anOrderOfThePageComesBeforeTheShuffle() {
        List<Long> best = Arrays.asList(103L, 100L, 999L, 104L);
        ShuffledCursor cursor = (ShuffledCursor) ShuffledCursor.arrange(videos(5), best, new FolderShuffle());
        assertEquals("the ones without a place last", Arrays.asList(103L, 100L, 104L, 101L, 102L), ids(cursor));
        assertEquals(Arrays.asList("103", "100", "104", "101", "102"), cursor.getKeys());

        FolderShuffle shuffle = shuffled(5, 5);
        ShuffledCursor shuffled = (ShuffledCursor) ShuffledCursor.arrange(videos(5), best, shuffle);
        List<Long> expected = new ArrayList<>();
        for (int row : shuffle.order(cursor.getKeys())) expected.add(Long.valueOf(cursor.getKeys().get(row)));
        assertEquals(expected, ids(shuffled));
        assertEquals("what sorting goes back to", cursor.getKeys(), shuffled.getKeys());
    }

    @Test
    public void aShuffledCursorNeverMovesThroughItsSource() {
        CountingCursor source = new CountingCursor(videos(50));
        ShuffledCursor cursor = (ShuffledCursor) ShuffledCursor.arrange(source, null, shuffled(50, 5));
        int movesToLoad = source.moves;
        // the copy reads the database cursor in its order, not in the shuffled one
        assertEquals(0, source.jumps);
        for (int position : new int[]{40, 3, 27, 49, 0, 12}) assertTrue(cursor.moveToPosition(position));
        ids(cursor);
        assertEquals(movesToLoad, source.moves);
        // the keys stay in the sort order
        assertEquals("100", cursor.getKeys().get(0));
        assertEquals("149", cursor.getKeys().get(49));
    }

    @Test
    public void closingClosesTheSourceWhichTheLoaderWatches() {
        CountingCursor source = new CountingCursor(videos(4));
        Cursor cursor = ShuffledCursor.arrange(source, null, shuffled(4, 9));
        cursor.registerContentObserver(new ContentObserver(null) {});
        assertTrue(source.observed);
        cursor.close();
        assertTrue(source.isClosed());
        assertTrue(cursor.isClosed());
    }

    @Test
    public void keepsTheValuesOfEveryType() {
        MatrixCursor source = new MatrixCursor(new String[]{BaseColumns._ID, "name", "rating", "cover", "blob"});
        source.addRow(new Object[]{1L, "a", 7.5d, null, new byte[]{1, 2}});
        source.addRow(new Object[]{2L, "b", 3.25d, "/c.jpg", null});
        Cursor cursor = ShuffledCursor.arrange(source, null, shuffled(2, 1));
        for (boolean more = cursor.moveToFirst(); more; more = cursor.moveToNext()) {
            if (cursor.getLong(0) == 1L) {
                assertEquals("a", cursor.getString(1));
                assertEquals(7.5d, cursor.getDouble(2), 0);
                assertTrue(cursor.isNull(3));
                assertEquals(2, cursor.getBlob(4).length);
            } else {
                assertEquals(Cursor.FIELD_TYPE_FLOAT, cursor.getType(2));
                assertEquals("/c.jpg", cursor.getString(3));
                assertTrue(cursor.isNull(4));
            }
        }
    }

    @Test
    public void shuffleKeepsTheVideosAndIsRepeatable() {
        FolderShuffle shuffle = new FolderShuffle();
        shuffle.order(java.util.Arrays.asList("100", "101", "102", "103", "104", "105"));
        shuffle.shuffle(new Random(7), 0);
        List<Long> sorted = ids(videos(6));
        List<Long> first = ids(ShuffledCursor.arrange(videos(6), null, shuffle));
        List<Long> second = ids(ShuffledCursor.arrange(videos(6), null, shuffle));
        assertEquals(first, second);
        assertNotEquals(sorted, first);
        List<Long> copy = new ArrayList<>(first);
        java.util.Collections.sort(copy);
        assertEquals(sorted, copy);
    }

    @Test
    public void positionsFollowTheShuffledOrder() {
        FolderShuffle shuffle = new FolderShuffle();
        shuffle.order(java.util.Arrays.asList("100", "101", "102"));
        shuffle.shuffle(new Random(3), 0);
        Cursor cursor = ShuffledCursor.arrange(videos(3), null, shuffle);
        List<Long> order = ids(cursor);
        assertTrue(cursor.isAfterLast());
        assertEquals(3, cursor.getPosition());
        assertTrue(cursor.moveToLast());
        assertTrue(cursor.isLast());
        assertEquals(order.get(2).longValue(), cursor.getLong(0));
        assertTrue(cursor.moveToPosition(1));
        assertEquals(order.get(1).longValue(), cursor.getLong(0));
        assertTrue(cursor.moveToPrevious());
        assertTrue(cursor.isFirst());
        assertFalse(cursor.moveToPrevious());
        assertTrue(cursor.isBeforeFirst());
        assertFalse(cursor.moveToPosition(3));
    }
}
