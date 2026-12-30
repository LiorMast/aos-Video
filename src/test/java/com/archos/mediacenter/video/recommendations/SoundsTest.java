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

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SoundsTest {

    private static final int BANDS = SoundBands.COUNT;
    private static final int MOMENTS = 100;

    /** How loud a band is at a moment. */
    private interface Sound {
        int get(int moment, int band);
    }

    private static byte[] of(Sound sound) {
        byte[] bands = new byte[MOMENTS * BANDS];
        for (int i = 0; i < bands.length; i++) bands[i] = (byte) sound.get(i / BANDS, i % BANDS);
        return Sounds.of(bands);
    }

    private static int[] part(byte[] values, int part) {
        int[] numbers = new int[BANDS];
        for (int band = 0; band < BANDS; band++) numbers[band] = values[part * BANDS + band] & 0xff;
        return numbers;
    }

    private static int[] all(int value) {
        int[] numbers = new int[BANDS];
        Arrays.fill(numbers, value);
        return numbers;
    }

    @Test
    public void theLevelsAreTheOnesOfTheBandsAmongEachOther() {
        byte[] low = of((moment, band) -> band < 16 ? 160 : 120);
        assertEquals(Sounds.LENGTH, low.length);
        assertEquals(128 + 20, part(low, 0)[0]);
        assertEquals(128 - 20, part(low, 0)[31]);
        // the same recording, turned down
        assertArrayEquals(low, of((moment, band) -> band < 16 ? 140 : 100));
    }

    @Test
    public void howMuchABandVariesAndHowFastItChangesAreTwoThings() {
        byte[] steady = of((moment, band) -> 150);
        byte[] fast = of((moment, band) -> moment % 2 == 0 ? 140 : 160);
        byte[] slow = of((moment, band) -> moment < 50 ? 140 : 160);
        assertArrayEquals(all(0), part(steady, 1));
        assertArrayEquals(all(0), part(steady, 2));
        assertArrayEquals("4 for each step", all(40), part(fast, 1));
        assertArrayEquals(all(40), part(slow, 1));
        assertArrayEquals("8 for each step", all(160), part(fast, 2));
        assertArrayEquals("once in 99", all(2), part(slow, 2));
    }

    @Test
    public void quietMomentsOnlyCountAsQuiet() {
        byte[] talking = of((moment, band) -> 100 + band);
        byte[] pauses = of((moment, band) -> moment >= 40 && moment < 60 ? 79 : 100 + band);
        assertEquals(255, talking[Sounds.LENGTH - 1] & 0xff);
        assertEquals(204, pauses[Sounds.LENGTH - 1] & 0xff);
        assertArrayEquals(Arrays.copyOf(talking, 3 * BANDS), Arrays.copyOf(pauses, 3 * BANDS));
        // as when the video is shorter than what is listened to
        assertArrayEquals(pauses, of((moment, band) -> moment < 80 ? 100 + band : 0));
    }

    @Test
    public void theValuesStayInAByte() {
        byte[] values = of((moment, band) -> band == 0 ? 255 : moment % 2 == 0 ? 1 : 255);
        assertEquals(255, part(values, 1)[31]);
        assertEquals(255, part(values, 2)[31]);
        byte[] whistle = of((moment, band) -> band == 0 ? 255 : 1);
        assertEquals(255, part(whistle, 0)[0]);
        assertTrue(part(whistle, 0)[1] >= 0);
    }

    @Test
    public void aVideoWithoutSoundIsKnownAsThat() {
        assertEquals("quiet", 0, of((moment, band) -> 79).length);
        assertEquals("less than 2 seconds", 0, of((moment, band) -> moment < 15 ? 150 : 0).length);
        assertEquals(Sounds.LENGTH, of((moment, band) -> moment < 16 ? 150 : 0).length);
        assertEquals("no sound track", 0, Sounds.of(new byte[0]).length);
        assertNull("can't be read", Sounds.of(null));
    }
}
