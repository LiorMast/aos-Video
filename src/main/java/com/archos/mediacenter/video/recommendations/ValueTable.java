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

import java.util.List;

/**
 * Something that is known of each video as a list of values (Sounds, PictureModel), and how alike two videos
 * are by it, from 0 to 1: by the angle between what is unusual about each, compared with the others. Never
 * changes once made: several threads can use it.
 */
final class ValueTable {

    // a value is that many standard deviations away from the usual one at most
    private static final double MOST = 3;

    private final int mLength;
    private final double mUnlike;
    private final float mUnlikeCosine;
    // how unusual each value of each video is, from -127 to 127
    private final byte[] mValues;
    // what makes the length of these values 1, 0 for a video of which they are unknown
    private final float[] mScales;

    /**
     * @param videos the values of each video, from 0 to 255, or null if they are unknown
     * @param length how many values each one has
     * @param unlike from that angle on, two videos have nothing in common. A quarter of a turn is what two that
     * have nothing to do with each other have
     */
    ValueTable(List<byte[]> videos, int length, double unlike) {
        mLength = length;
        mUnlike = unlike;
        mUnlikeCosine = (float) Math.cos(unlike);
        mValues = new byte[videos.size() * length];
        mScales = new float[videos.size()];
        double[] means = new double[length];
        double[] deviations = new double[length];
        measure(videos, means, deviations);
        for (int video = 0; video < mScales.length; video++) {
            byte[] values = videos.get(video);
            if (values == null) continue;
            int squares = 0;
            for (int i = 0; i < length; i++) {
                if (deviations[i] == 0) continue;
                double unusual = ((values[i] & 0xff) - means[i]) / deviations[i];
                int value = (int) Math.round(Math.max(-MOST, Math.min(MOST, unusual)) * 127 / MOST);
                mValues[video * length + i] = (byte) value;
                squares += value * value;
            }
            if (squares > 0) mScales[video] = (float) (1 / Math.sqrt(squares));
        }
    }

    private static void measure(List<byte[]> videos, double[] means, double[] deviations) {
        int count = 0;
        for (byte[] values : videos) {
            if (values == null) continue;
            count++;
            for (int i = 0; i < means.length; i++) {
                int value = values[i] & 0xff;
                means[i] += value;
                deviations[i] += value * value;
            }
        }
        for (int i = 0; i < means.length && count > 0; i++) {
            means[i] /= count;
            deviations[i] = Math.sqrt(Math.max(0, deviations[i] / count - means[i] * means[i]));
        }
    }

    float similarity(int video, int other) {
        float scale = mScales[video] * mScales[other];
        if (scale == 0) return 0;
        byte[] values = mValues;
        int length = mLength;
        int product = 0;
        for (int i = 0, a = video * length, b = other * length; i < length; i++)
            product += values[a + i] * values[b + i];
        float cosine = product * scale;
        // most videos: the angle takes longer to work out
        if (cosine <= mUnlikeCosine) return 0;
        return (float) (1 - Math.acos(Math.min(1, cosine)) / mUnlike);
    }

    /** Adds weight * similarity(video, i) to likeness[i], for each i. */
    void addSimilarities(int video, float weight, float[] likeness) {
        if (mScales[video] == 0) return;
        for (int other = 0; other < likeness.length; other++) likeness[other] += weight * similarity(video, other);
    }
}
