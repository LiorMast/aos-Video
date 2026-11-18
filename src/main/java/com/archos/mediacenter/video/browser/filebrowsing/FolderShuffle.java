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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Display order of the files of a folder: the sort order, or a shuffle remembered with the
 * last {@link #MAX_PREVIOUS} shuffles before it.
 *
 * A shuffle is a seed: each file is ranked by mixing the seed with its key, so the same shuffle
 * gives the same order on every rebuild of the list, whatever the sort order of the input, and
 * the other files keep their relative order when one is added or removed.
 */
public final class FolderShuffle {

    static final int MAX_PREVIOUS = 3;

    // a few draws are enough: two files have one chance in two to come out in the shown order
    private static final int MAX_DRAWS = 32;

    public static final class Entry {
        public final long seed;
        public final long createdAtMs;

        Entry(long seed, long createdAtMs) {
            this.seed = seed;
            this.createdAtMs = createdAtMs;
        }
    }

    private Entry mCurrent; // null: sort order
    private final ArrayList<Entry> mPrevious = new ArrayList<>(); // most recent first
    private List<String> mLastKeys = Collections.emptyList();

    public boolean isShuffled() {
        return mCurrent != null;
    }

    public Entry getCurrent() {
        return mCurrent;
    }

    public List<Entry> getPrevious() {
        return Collections.unmodifiableList(mPrevious);
    }

    public boolean hasHistory() {
        return mCurrent != null || !mPrevious.isEmpty();
    }

    /**
     * @return the display position of each key: order[i] is the index in keys of the file to show
     * at position i. The keys are remembered for {@link #shuffle}.
     */
    public int[] order(List<String> keys) {
        setKeys(keys);
        return mCurrent == null ? identity(keys.size()) : order(mCurrent.seed, keys);
    }

    /** Remembers the keys shown, in the sort order, for {@link #shuffle}, when another copy ordered them. */
    public void setKeys(List<String> keys) {
        mLastKeys = new ArrayList<>(keys);
    }

    /** Switches to a new shuffle, whose order differs from the shown one when there are 2 files or more. */
    public void shuffle(Random random, long nowMs) {
        int[] shown = mCurrent == null ? identity(mLastKeys.size()) : order(mCurrent.seed, mLastKeys);
        long seed = random.nextLong();
        for (int draw = 1; draw < MAX_DRAWS && mLastKeys.size() > 1
                && Arrays.equals(order(seed, mLastKeys), shown); draw++) {
            seed = random.nextLong();
        }
        if (mCurrent != null) remember(mCurrent);
        mCurrent = new Entry(seed, nowMs);
    }

    /** Brings back an earlier shuffle; the current one takes its place in the history. */
    public void select(int previousIndex) {
        Entry selected = mPrevious.remove(previousIndex);
        if (mCurrent != null) mPrevious.add(0, mCurrent);
        mCurrent = selected;
    }

    /** Back to the sort order; the current shuffle stays in the history. */
    public void showSorted() {
        if (mCurrent != null) {
            remember(mCurrent);
            mCurrent = null;
        }
    }

    /** [current?1:0, current seed, current time, previous count, (seed, time)...] */
    public long[] toLongArray() {
        long[] state = new long[4 + 2 * mPrevious.size()];
        if (mCurrent != null) {
            state[0] = 1;
            state[1] = mCurrent.seed;
            state[2] = mCurrent.createdAtMs;
        }
        state[3] = mPrevious.size();
        for (int i = 0; i < mPrevious.size(); i++) {
            state[4 + 2 * i] = mPrevious.get(i).seed;
            state[5 + 2 * i] = mPrevious.get(i).createdAtMs;
        }
        return state;
    }

    /** @return the shuffle saved by {@link #toLongArray}, or the sort order if state is not one */
    public static FolderShuffle fromLongArray(long[] state) {
        FolderShuffle shuffle = new FolderShuffle();
        if (state == null || state.length < 4 || (state[0] != 0 && state[0] != 1)
                || state[3] < 0 || state[3] > MAX_PREVIOUS || state.length != 4 + 2 * state[3]) {
            return shuffle;
        }
        if (state[0] == 1) shuffle.mCurrent = new Entry(state[1], state[2]);
        for (int i = 0; i < state[3]; i++) {
            shuffle.mPrevious.add(new Entry(state[4 + 2 * i], state[5 + 2 * i]));
        }
        return shuffle;
    }

    private void remember(Entry entry) {
        mPrevious.add(0, entry);
        while (mPrevious.size() > MAX_PREVIOUS) mPrevious.remove(mPrevious.size() - 1);
    }

    private static int[] order(long seed, List<String> keys) {
        int n = keys.size();
        long[] ranks = new long[n];
        Integer[] positions = new Integer[n];
        for (int i = 0; i < n; i++) {
            ranks[i] = rank(seed, keys.get(i));
            positions[i] = i;
        }
        // ties (keys with the same hash code) keep the input order
        Arrays.sort(positions, (a, b) -> ranks[a] != ranks[b] ? Long.compare(ranks[a], ranks[b]) : Integer.compare(a, b));
        int[] order = new int[n];
        for (int i = 0; i < n; i++) order[i] = positions[i];
        return order;
    }

    // SplitMix64 finalizer: distinct key hash codes give distinct ranks for a given seed
    private static long rank(long seed, String key) {
        long z = seed + 0x9E3779B97F4A7C15L * (key.hashCode() + 1L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static int[] identity(int n) {
        int[] order = new int[n];
        for (int i = 0; i < n; i++) order[i] = i;
        return order;
    }
}
