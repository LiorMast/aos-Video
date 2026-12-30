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

public class SoundTableTest {

    private final List<byte[]> mSounds = new ArrayList<>();

    // each one sounds like no other
    private static byte[] sound(int seed) {
        byte[] values = new byte[Sounds.LENGTH];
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
    private SoundTable amongOthers() {
        for (int i = 0; i < 200; i++) mSounds.add(sound(1000 + i));
        return new SoundTable(mSounds);
    }

    @Test
    public void whatSoundsTheSameIsAlike() {
        mSounds.addAll(Arrays.asList(sound(1), sound(1), sound(2), mix(sound(1), sound(3), 80)));
        SoundTable table = amongOthers();
        assertEquals(1, table.similarity(0, 1), 0.01);
        assertEquals(0, table.similarity(0, 2), 0.01);
        float mostly = table.similarity(0, 3);
        assertTrue("mostly the same: " + mostly, mostly > 0.3 && mostly < 0.8);
        assertEquals(mostly, table.similarity(3, 0), 0);
    }

    @Test
    public void whatEveryoneHasTellsNothing() {
        // one half is the same in the whole library
        for (int i = 0; i < 2; i++) mSounds.add(mix(sound(5), sound(10 + i), 48));
        for (int i = 0; i < 200; i++) mSounds.add(mix(sound(5), sound(1000 + i), 48));
        assertEquals(0, new SoundTable(mSounds).similarity(0, 1), 0.01);
    }

    @Test
    public void anUnknownSoundIsLikeNoOther() {
        mSounds.addAll(Arrays.asList(null, null, sound(1)));
        SoundTable table = amongOthers();
        assertEquals(0, table.similarity(0, 1), 0);
        assertEquals(0, table.similarity(0, 2), 0);
        assertEquals(0, table.similarity(2, 0), 0);
    }

    @Test
    public void withoutAnotherSoundThereIsNothingToCompare() {
        mSounds.addAll(Arrays.asList(sound(1), null));
        assertEquals(0, new SoundTable(mSounds).similarity(0, 0), 0);
        assertEquals(0, new SoundTable(Arrays.asList(null, null)).similarity(0, 1), 0);
    }

    @Test
    public void theSimilaritiesToAllAreTheSameAsBetweenTwo() {
        mSounds.addAll(Arrays.asList(sound(1), mix(sound(1), sound(3), 80), null));
        SoundTable table = amongOthers();
        float[] all = new float[mSounds.size()];
        Arrays.fill(all, 1);
        table.addSimilarities(0, 0.5f, all);
        for (int i = 0; i < all.length; i++) assertEquals("video " + i, 1 + 0.5f * table.similarity(0, i), all[i], 1e-6);
        all = new float[mSounds.size()];
        table.addSimilarities(2, 0.5f, all);
        for (float one : all) assertEquals(0, one, 0);
    }
}
