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
 * How alike videos sound, from 0 to 1, by what is unusual in the sound of each one compared with the others
 * (Sounds). Never changes once made: several threads can use it.
 */
final class SoundTable {

    // of the angle between what is unusual in two sounds: from there on they have nothing in common. A quarter
    // of a turn is what two that have nothing to do with each other have
    private static final double UNLIKE = 0.4 * Math.PI;
    private static final float UNLIKE_COSINE = (float) Math.cos(UNLIKE);
    // a value is that many standard deviations away from the usual one at most
    private static final double MOST = 3;

    // how unusual each value of each sound is, from -127 to 127
    private final byte[] mValues;
    // what makes the length of these values 1, 0 for an unknown sound
    private final float[] mScales;

    /** @param sounds from Sounds, null for an unknown one */
    SoundTable(List<byte[]> sounds) {
        mValues = new byte[sounds.size() * Sounds.LENGTH];
        mScales = new float[sounds.size()];
        double[] means = new double[Sounds.LENGTH];
        double[] deviations = new double[Sounds.LENGTH];
        measure(sounds, means, deviations);
        for (int video = 0; video < mScales.length; video++) {
            byte[] sound = sounds.get(video);
            if (sound == null) continue;
            int squares = 0;
            for (int i = 0; i < Sounds.LENGTH; i++) {
                if (deviations[i] == 0) continue;
                double unusual = ((sound[i] & 0xff) - means[i]) / deviations[i];
                int value = (int) Math.round(Math.max(-MOST, Math.min(MOST, unusual)) * 127 / MOST);
                mValues[video * Sounds.LENGTH + i] = (byte) value;
                squares += value * value;
            }
            if (squares > 0) mScales[video] = (float) (1 / Math.sqrt(squares));
        }
    }

    private static void measure(List<byte[]> sounds, double[] means, double[] deviations) {
        int count = 0;
        for (byte[] sound : sounds) {
            if (sound == null) continue;
            count++;
            for (int i = 0; i < Sounds.LENGTH; i++) {
                int value = sound[i] & 0xff;
                means[i] += value;
                deviations[i] += value * value;
            }
        }
        for (int i = 0; i < Sounds.LENGTH && count > 0; i++) {
            means[i] /= count;
            deviations[i] = Math.sqrt(Math.max(0, deviations[i] / count - means[i] * means[i]));
        }
    }

    float similarity(int video, int other) {
        float scale = mScales[video] * mScales[other];
        if (scale == 0) return 0;
        byte[] values = mValues;
        int product = 0;
        for (int i = 0, a = video * Sounds.LENGTH, b = other * Sounds.LENGTH; i < Sounds.LENGTH; i++)
            product += values[a + i] * values[b + i];
        float cosine = product * scale;
        // most videos: the angle takes longer to work out
        if (cosine <= UNLIKE_COSINE) return 0;
        return (float) (1 - Math.acos(Math.min(1, cosine)) / UNLIKE);
    }

    /** Adds weight * similarity(video, i) to likeness[i], for each i. */
    void addSimilarities(int video, float weight, float[] likeness) {
        if (mScales[video] == 0) return;
        for (int other = 0; other < likeness.length; other++) likeness[other] += weight * similarity(video, other);
    }
}
