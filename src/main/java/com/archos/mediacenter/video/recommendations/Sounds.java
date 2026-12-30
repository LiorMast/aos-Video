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

import java.io.File;

/**
 * What a video sounds like: which pitches are loud, how much each one varies and how fast it changes, and
 * how little of it is quiet. That tells speech from music, and one kind of place or recording from another.
 */
final class Sounds {

    static final int LENGTH = 3 * SoundBands.COUNT + 1;

    // a moment is quiet if no band is louder than that, 80 dB below the loudest sound there is
    private static final int QUIET = 80;
    // less than 2 seconds tell nothing
    private static final int MIN_MOMENTS = 2 * SoundBands.PER_SECOND;
    // of a video without sound
    private static final byte[] NOTHING = {};

    private Sounds() {
    }

    /** @return the ones of the videos, in a file of that folder */
    static SavedScreenshots saved(File folder) {
        return new SavedScreenshots(folder, "sounds", LENGTH);
    }

    /**
     * @param bands from SoundBands.read
     * @return for each band how loud it is compared with the others (128 for as loud), then for each one how much
     * it varies, then for each one how much it changes from one moment to the next, and the share of moments that
     * are not quiet. No byte if nearly all are, null if the video can't be read
     */
    static byte[] of(byte[] bands) {
        if (bands == null) return null;
        int moments = bands.length / SoundBands.COUNT;
        double[] sums = new double[SoundBands.COUNT];
        double[] squares = new double[SoundBands.COUNT];
        double[] changes = new double[SoundBands.COUNT];
        int heard = 0;
        int changed = 0;
        boolean before = false;
        for (int moment = 0; moment < moments; moment++) {
            int start = moment * SoundBands.COUNT;
            boolean now = !isQuiet(bands, start);
            if (now) {
                heard++;
                if (before) changed++;
                for (int band = 0; band < SoundBands.COUNT; band++) {
                    int value = bands[start + band] & 0xff;
                    sums[band] += value;
                    squares[band] += value * value;
                    if (before) changes[band] += Math.abs(value - (bands[start + band - SoundBands.COUNT] & 0xff));
                }
            }
            before = now;
        }
        if (heard < MIN_MOMENTS) return NOTHING;

        double all = 0;
        for (double sum : sums) all += sum / heard / SoundBands.COUNT;
        byte[] values = new byte[LENGTH];
        for (int band = 0; band < SoundBands.COUNT; band++) {
            double mean = sums[band] / heard;
            values[band] = toByte(128 + mean - all);
            values[SoundBands.COUNT + band] = toByte(4 * Math.sqrt(Math.max(0, squares[band] / heard - mean * mean)));
            values[2 * SoundBands.COUNT + band] = toByte(8 * changes[band] / Math.max(1, changed));
        }
        values[LENGTH - 1] = toByte(255.0 * heard / moments);
        return values;
    }

    private static boolean isQuiet(byte[] bands, int start) {
        for (int band = 0; band < SoundBands.COUNT; band++) if ((bands[start + band] & 0xff) >= QUIET) return false;
        return true;
    }

    private static byte toByte(double value) {
        return (byte) Math.max(0, Math.min(255, Math.round(value)));
    }
}
