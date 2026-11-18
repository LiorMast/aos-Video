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

package com.archos.mediacenter.video.browser.filebrowsing;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class FolderShuffleTest {

    private static List<String> files(int n) {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < n; i++) keys.add("smb://nas/videos/video" + i + ".mkv");
        return keys;
    }

    /** The keys in display order. */
    private static List<String> shown(FolderShuffle shuffle, List<String> keys) {
        List<String> shown = new ArrayList<>();
        for (int i : shuffle.order(keys)) shown.add(keys.get(i));
        return shown;
    }

    private static FolderShuffle shuffled(List<String> keys, Random random, int times) {
        FolderShuffle shuffle = new FolderShuffle();
        shuffle.order(keys);
        for (int i = 0; i < times; i++) shuffle.shuffle(random, 1000L * i);
        return shuffle;
    }

    @Test
    public void sortOrderIsKeptUntilShuffled() {
        FolderShuffle shuffle = new FolderShuffle();
        List<String> keys = files(5);
        assertEquals(keys, shown(shuffle, keys));
        assertFalse(shuffle.isShuffled());
        assertFalse(shuffle.hasHistory());
    }

    @Test
    public void shuffleShowsEveryFileOnce() {
        List<String> keys = files(50);
        FolderShuffle shuffle = shuffled(keys, new Random(1), 1);
        List<String> shown = shown(shuffle, keys);
        assertNotEquals(keys, shown);
        List<String> sorted = new ArrayList<>(shown);
        Collections.sort(sorted);
        List<String> expected = new ArrayList<>(keys);
        Collections.sort(expected);
        assertEquals(expected, sorted);
    }

    @Test
    public void everyShuffleChangesTheShownOrder() {
        for (int n = 2; n <= 3; n++) {
            List<String> keys = files(n);
            FolderShuffle shuffle = new FolderShuffle();
            Random random = new Random(n);
            List<String> before = shown(shuffle, keys);
            for (int press = 0; press < 200; press++) {
                shuffle.shuffle(random, press);
                List<String> after = shown(shuffle, keys);
                assertNotEquals("press " + press + " with " + n + " files", before, after);
                before = after;
            }
        }
    }

    @Test
    public void everyShuffleChangesTheOrderOfACopyGivenTheKeys() {
        // the library pages order the videos in a copy of the shuffle (loader thread), then give the keys back
        for (int n = 2; n <= 3; n++) {
            List<String> keys = files(n);
            FolderShuffle page = new FolderShuffle();
            Random random = new Random(n);
            List<String> before = shown(FolderShuffle.fromLongArray(page.toLongArray()), keys);
            for (int press = 0; press < 200; press++) {
                page.setKeys(keys);
                page.shuffle(random, press);
                List<String> after = shown(FolderShuffle.fromLongArray(page.toLongArray()), keys);
                assertNotEquals("press " + press + " with " + n + " files", before, after);
                before = after;
            }
        }
    }

    @Test
    public void aShuffleIsStableAcrossRebuildsAndSortOrders() {
        List<String> keys = files(30);
        FolderShuffle shuffle = shuffled(keys, new Random(2), 1);
        List<String> first = shown(shuffle, keys);
        assertEquals(first, shown(shuffle, keys));
        List<String> reversed = new ArrayList<>(keys);
        Collections.reverse(reversed);
        assertEquals(first, shown(shuffle, reversed));
    }

    @Test
    public void removingAFileKeepsTheOthersInOrder() {
        List<String> keys = files(30);
        FolderShuffle shuffle = shuffled(keys, new Random(3), 1);
        List<String> before = shown(shuffle, keys);
        String removed = keys.get(7);
        List<String> fewer = new ArrayList<>(keys);
        fewer.remove(removed);
        List<String> expected = new ArrayList<>(before);
        expected.remove(removed);
        assertEquals(expected, shown(shuffle, fewer));
    }

    @Test
    public void historyKeepsTheLastThreeShufflesNewestFirst() {
        FolderShuffle shuffle = shuffled(files(10), new Random(4), 5);
        assertEquals(4000L, shuffle.getCurrent().createdAtMs);
        List<FolderShuffle.Entry> previous = shuffle.getPrevious();
        assertEquals(FolderShuffle.MAX_PREVIOUS, previous.size());
        assertEquals(3000L, previous.get(0).createdAtMs);
        assertEquals(2000L, previous.get(1).createdAtMs);
        assertEquals(1000L, previous.get(2).createdAtMs);
    }

    @Test
    public void selectBringsBackAnEarlierShuffleAndKeepsTheCurrentOne() {
        List<String> keys = files(20);
        FolderShuffle shuffle = new FolderShuffle();
        shuffle.order(keys);
        Random random = new Random(5);
        List<List<String>> orders = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            shuffle.shuffle(random, i);
            orders.add(shown(shuffle, keys));
        }
        FolderShuffle.Entry current = shuffle.getCurrent();
        FolderShuffle.Entry wanted = shuffle.getPrevious().get(1); // made by the second press

        shuffle.select(1);

        assertSame(wanted, shuffle.getCurrent());
        assertEquals(orders.get(1), shown(shuffle, keys));
        assertEquals(FolderShuffle.MAX_PREVIOUS, shuffle.getPrevious().size());
        assertSame(current, shuffle.getPrevious().get(0));
    }

    @Test
    public void sortOrderKeepsTheShuffleInTheHistory() {
        List<String> keys = files(10);
        FolderShuffle shuffle = shuffled(keys, new Random(6), 4);
        FolderShuffle.Entry current = shuffle.getCurrent();

        shuffle.showSorted();

        assertFalse(shuffle.isShuffled());
        assertTrue(shuffle.hasHistory());
        assertEquals(keys, shown(shuffle, keys));
        assertSame(current, shuffle.getPrevious().get(0));
        assertEquals(FolderShuffle.MAX_PREVIOUS, shuffle.getPrevious().size());

        shuffle.select(0);
        assertSame(current, shuffle.getCurrent());
        assertEquals(FolderShuffle.MAX_PREVIOUS - 1, shuffle.getPrevious().size());
    }

    @Test
    public void savedStateRestoresTheOrderAndTheHistory() {
        List<String> keys = files(25);
        FolderShuffle shuffle = shuffled(keys, new Random(7), 3);
        FolderShuffle restored = FolderShuffle.fromLongArray(shuffle.toLongArray());
        assertEquals(shown(shuffle, keys), shown(restored, keys));
        assertEquals(shuffle.getCurrent().createdAtMs, restored.getCurrent().createdAtMs);
        assertEquals(shuffle.getPrevious().size(), restored.getPrevious().size());
        for (int i = 0; i < shuffle.getPrevious().size(); i++) {
            assertEquals(shuffle.getPrevious().get(i).seed, restored.getPrevious().get(i).seed);
            assertEquals(shuffle.getPrevious().get(i).createdAtMs, restored.getPrevious().get(i).createdAtMs);
        }

        shuffle.showSorted();
        restored = FolderShuffle.fromLongArray(shuffle.toLongArray());
        assertFalse(restored.isShuffled());
        assertArrayEquals(shuffle.toLongArray(), restored.toLongArray());
    }

    @Test
    public void malformedSavedStateFallsBackToTheSortOrder() {
        long[][] invalid = {
                null,
                {},
                {1, 2, 3},
                {2, 0, 0, 0},
                {0, 0, 0, 1},
                {0, 0, 0, 4, 1, 1, 2, 2, 3, 3, 4, 4},
                {1, 5, 5, -1},
        };
        for (long[] state : invalid) {
            FolderShuffle shuffle = FolderShuffle.fromLongArray(state);
            assertFalse(Arrays.toString(state), shuffle.hasHistory());
            assertNull(shuffle.getCurrent());
        }
    }

    @Test
    public void fewerThanTwoFilesDoNotBlockShuffling() {
        for (int n = 0; n <= 1; n++) {
            List<String> keys = files(n);
            FolderShuffle shuffle = shuffled(keys, new Random(8), 3);
            assertTrue(shuffle.isShuffled());
            assertEquals(keys, shown(shuffle, keys));
        }
    }
}
