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
 * The features a video has (its categories, the words of its name) and how much each one counts, made
 * of length 1: the product of two of them is their cosine similarity, from 0 (nothing shared) to 1.
 */
final class SparseVector {

    final int[] features;
    final float[] values;

    SparseVector(int[] features, float[] values) {
        this.features = features;
        this.values = values;
        normalize(values, 0, 1);
    }

    /** @return how alike the two are, from 0 to 1 */
    float similarity(SparseVector other) {
        float sum = 0;
        for (int i = 0; i < features.length; i++)
            for (int j = 0; j < other.features.length; j++)
                if (features[i] == other.features[j]) sum += values[i] * other.values[j];
        return sum;
    }

    /** Scales the vector made of every step-th value from start to length 1; a null one stays so. */
    static void normalize(float[] values, int start, int step) {
        double squares = 0;
        for (int i = start; i < values.length; i += step) squares += values[i] * values[i];
        if (squares == 0) return;
        float length = (float) Math.sqrt(squares);
        for (int i = start; i < values.length; i += step) values[i] /= length;
    }
}
