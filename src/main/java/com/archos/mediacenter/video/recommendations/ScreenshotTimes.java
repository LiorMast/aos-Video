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

/**
 * When the screenshots of a video are taken: most of them at its beginning and its end, where the videos of
 * a series or a site have the same intro and outro, and some around the middle.
 */
final class ScreenshotTimes {

    /** How many there are of each part: the beginning, the middle, the end, in this order. */
    static final int EACH = 3;
    static final int COUNT = 3 * EACH;

    // from the beginning, and back from the end, in a video of at least a minute
    private static final long[] FROM_EDGE_MS = {3000, 8000, 15000};
    private static final long WHOLE_MS = 60_000;

    private ScreenshotTimes() {
    }

    /** @return the times in milliseconds, in order; none if the duration is unknown */
    static long[] of(long durationMs) {
        if (durationMs <= 0) return new long[0];
        long[] times = new long[COUNT];
        for (int i = 0; i < EACH; i++) {
            long fromEdge = FROM_EDGE_MS[i] * Math.min(durationMs, WHOLE_MS) / WHOLE_MS;
            times[i] = fromEdge;
            times[EACH + i] = durationMs * (i + 1) / (EACH + 1);
            times[COUNT - 1 - i] = Math.min(durationMs - 1, durationMs - fromEdge);
        }
        return times;
    }
}
