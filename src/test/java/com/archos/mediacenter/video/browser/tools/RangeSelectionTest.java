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

package com.archos.mediacenter.video.browser.tools;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The range toggle of the selection bar: which items get ticked, whatever the views do. */
public class RangeSelectionTest {

    /** A list of which "/..." are folders and the others videos. */
    private static final class FakeList implements RangeSelection.Items {
        final List<String> names;
        final Set<Integer> ticked = new TreeSet<>();

        FakeList(String... names) {
            this.names = new ArrayList<>(Arrays.asList(names));
        }

        @Override
        public String keyAt(int position) {
            if (position < 0 || position >= names.size() || names.get(position).startsWith("/")) return null;
            return names.get(position);
        }

        @Override
        public boolean isTicked(int position) {
            return ticked.contains(position);
        }

        @Override
        public void setTicked(int position, boolean on) {
            if (on) ticked.add(position);
            else ticked.remove(position);
        }
    }

    private final FakeList mList = new FakeList("a", "b", "c", "d", "e", "f", "g", "h");
    private final RangeSelection mRange = new RangeSelection();

    // the list view changes the tick of a tapped item before it tells
    private void tap(int position) {
        mList.setTicked(position, !mList.isTicked(position));
        mRange.onTapped(position, mList);
    }

    private void assertTicked(Integer... positions) {
        assertEquals(new TreeSet<>(Arrays.asList(positions)), mList.ticked);
    }

    @Test
    public void tapsOnlyTickWhileItIsOff() {
        tap(1);
        tap(4);
        assertTicked(1, 4);
        tap(1);
        assertTicked(4);
    }

    @Test
    public void theVideosFromTheFirstToTheLastAreTicked() {
        tap(2);
        mRange.setOn(true);
        assertTrue(mRange.hasStart());
        tap(5);
        assertTicked(2, 3, 4, 5);
    }

    @Test
    public void theLastVideoCanComeBeforeTheFirst() {
        tap(5);
        mRange.setOn(true);
        tap(2);
        assertTicked(2, 3, 4, 5);
    }

    @Test
    public void withNothingTickedTheFirstTapStartsTheRange() {
        mRange.setOn(true);
        assertFalse(mRange.hasStart());
        tap(1);
        assertTrue(mRange.hasStart());
        assertTicked(1);
        tap(3);
        assertTicked(1, 2, 3);
    }

    @Test
    public void anotherTapMovesTheEnd() {
        tap(2);
        mRange.setOn(true);
        tap(6);
        assertTicked(2, 3, 4, 5, 6);
        tap(4); // in the range: it shrinks
        assertTicked(2, 3, 4);
        tap(0); // on the other side of the first video
        assertTicked(0, 1, 2);
        tap(2); // the first video itself
        assertTicked(2);
    }

    @Test
    public void whatWasTickedBeforeStays() {
        tap(4);
        tap(7);
        tap(2);
        mRange.setOn(true);
        tap(5);
        assertTicked(2, 3, 4, 5, 7);
        tap(3);
        assertTicked(2, 3, 4, 7);
        tap(4); // it was ticked already: the tap must not untick it
        assertTicked(2, 3, 4, 7);
    }

    @Test
    public void aSecondRangeKeepsTheFirst() {
        tap(0);
        mRange.setOn(true);
        tap(2);
        mRange.setOn(false);
        tap(5);
        mRange.setOn(true);
        tap(7);
        assertTicked(0, 1, 2, 5, 6, 7);
    }

    @Test
    public void untickingAVideoLeavesNoFirstVideo() {
        tap(2);
        tap(2);
        assertFalse(mRange.hasStart());
        mRange.setOn(true);
        tap(5);
        assertTicked(5);
    }

    @Test
    public void foldersAreNeitherTickedNorAnEnd() {
        FakeList list = new FakeList("a", "/folder", "b", "c");
        list.setTicked(0, true);
        mRange.onTapped(0, list);
        mRange.setOn(true);
        list.setTicked(3, true);
        mRange.onTapped(3, list);
        assertEquals(new TreeSet<>(Arrays.asList(0, 2, 3)), list.ticked);
        // tapped itself, the folder is only ticked
        list.setTicked(1, true);
        mRange.onTapped(1, list);
        assertEquals(new TreeSet<>(Arrays.asList(0, 1, 2, 3)), list.ticked);
    }

    @Test
    public void aListInAnotherOrderStartsANewRange() {
        tap(1);
        mRange.setOn(true);
        tap(3);
        Collections.reverse(mList.names);
        mList.ticked.clear();
        tap(6);
        assertTicked(6);
        tap(7);
        assertTicked(6, 7);
    }
}
