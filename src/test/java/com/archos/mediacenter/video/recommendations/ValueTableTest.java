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

package com.archos.mediacenter.video.recommendations;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ValueTableTest {

    private static final int LENGTH = 97;

    private final List<byte[]> mVideos = new ArrayList<>();

    private static ValueTable table(List<byte[]> videos) {
        return new ValueTable(videos, LENGTH, 0.4 * Math.PI);
    }

    // each one is like no other
    private static byte[] values(int seed) {
        byte[] values = new byte[LENGTH];
        new Random(seed).nextBytes(values);
        return values;
    }

    /** @return the first values of one and the others of another one */
    private static byte[] mix(byte[] first, byte[] then, int count) {
        byte[] mix = then.clone();
        System.arraycopy(first, 0, mix, 0, count);
        return mix;
    }

    // enough others to tell what is usual
    private ValueTable amongOthers() {
        for (int i = 0; i < 200; i++) mVideos.add(values(1000 + i));
        return table(mVideos);
    }

    @Test
    public void theSameValuesAreAlike() {
        mVideos.addAll(Arrays.asList(values(1), values(1), values(2), mix(values(1), values(3), 80)));
        ValueTable table = amongOthers();
        assertEquals(1, table.similarity(0, 1), 0.01);
        assertEquals(0, table.similarity(0, 2), 0.01);
        float mostly = table.similarity(0, 3);
        assertTrue("mostly the same: " + mostly, mostly > 0.3 && mostly < 0.8);
        assertEquals(mostly, table.similarity(3, 0), 0);
    }

    @Test
    public void whatEveryoneHasTellsNothing() {
        // one half is the same in the whole library
        for (int i = 0; i < 2; i++) mVideos.add(mix(values(5), values(10 + i), 48));
        for (int i = 0; i < 200; i++) mVideos.add(mix(values(5), values(1000 + i), 48));
        assertEquals(0, table(mVideos).similarity(0, 1), 0.01);
    }

    @Test
    public void aVideoWithoutValuesIsLikeNoOther() {
        mVideos.addAll(Arrays.asList(null, null, values(1)));
        ValueTable table = amongOthers();
        assertEquals(0, table.similarity(0, 1), 0);
        assertEquals(0, table.similarity(0, 2), 0);
        assertEquals(0, table.similarity(2, 0), 0);
    }

    @Test
    public void withoutAnotherVideoThereIsNothingToCompare() {
        mVideos.addAll(Arrays.asList(values(1), null));
        assertEquals(0, table(mVideos).similarity(0, 0), 0);
        assertEquals(0, table(Arrays.asList(null, null)).similarity(0, 1), 0);
    }

    @Test
    public void theSimilaritiesToAllAreTheSameAsBetweenTwo() {
        mVideos.addAll(Arrays.asList(values(1), mix(values(1), values(3), 80), null));
        ValueTable table = amongOthers();
        float[] all = new float[mVideos.size()];
        Arrays.fill(all, 1);
        table.addSimilarities(0, 0.5f, all);
        for (int i = 0; i < all.length; i++) assertEquals("video " + i, 1 + 0.5f * table.similarity(0, i), all[i], 1e-6);
        all = new float[mVideos.size()];
        table.addSimilarities(2, 0.5f, all);
        for (float one : all) assertEquals(0, one, 0);
    }

    @Test
    public void howFarApartNothingIsInCommonAnyMoreIsUpToTheCaller() {
        mVideos.addAll(Arrays.asList(values(1), mix(values(1), values(3), 60)));
        float narrow = amongOthers().similarity(0, 1);
        float wide = new ValueTable(mVideos, LENGTH, 0.5 * Math.PI).similarity(0, 1);
        assertTrue(narrow + " and " + wide, narrow > 0 && wide > narrow && wide < 1);
    }
}
