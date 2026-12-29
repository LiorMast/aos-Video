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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ScreenshotTimesTest {

    private static final long MINUTE = 60_000;

    @Test
    public void theyAreAtTheBeginningAroundTheMiddleAndAtTheEnd() {
        assertArrayEquals(new long[]{3000, 8000, 15000, 5 * MINUTE, 10 * MINUTE, 15 * MINUTE,
                20 * MINUTE - 15000, 20 * MINUTE - 8000, 20 * MINUTE - 3000}, ScreenshotTimes.of(20 * MINUTE));
    }

    @Test
    public void inAShortVideoTheyAreCloserTogether() {
        for (long duration : new long[]{500, 5000, 20000, 59000, 61000}) {
            long[] times = ScreenshotTimes.of(duration);
            assertEquals(ScreenshotTimes.COUNT, times.length);
            assertTrue(times[0] >= 0);
            for (int i = 1; i < times.length; i++) assertTrue(duration + ": " + times[i], times[i] >= times[i - 1]);
            assertTrue("before the end of " + duration, times[times.length - 1] < duration);
        }
        assertArrayEquals(new long[]{1500, 4000, 7500, 7500, 15000, 22500, 22500, 26000, 28500}, ScreenshotTimes.of(30000));
    }

    @Test
    public void thereAreNoneWithoutADuration() {
        assertEquals(0, ScreenshotTimes.of(0).length);
        assertEquals(0, ScreenshotTimes.of(-1).length);
    }
}
