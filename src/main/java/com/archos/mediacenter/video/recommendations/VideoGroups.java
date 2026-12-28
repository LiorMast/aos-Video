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

import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Groups videos that are alike, whatever the user called them: a spherical k-means on their vectors
 * (each group has a center, every video joins the group with the most similar one, the centers move to
 * the middle of their videos, and so on). The same videos always give the same groups.
 */
final class VideoGroups {

    /** The group of a video that is like no other. */
    static final int NONE = -1;
    // the centers take featureCount * groups floats
    static final int MAX_GROUPS = 100;
    private static final int MAX_ROUNDS = 12;

    private VideoGroups() {
    }

    /** @return how many groups suit a library of that many videos */
    static int countFor(int videos) {
        return (int) Math.max(1, Math.min(MAX_GROUPS, Math.round(Math.sqrt(videos / 2.0))));
    }

    /**
     * @param featureCount the features of the vectors are lower than it
     * @param count how many groups to make at most
     * @return the group of each vector, or NONE
     */
    static int[] group(List<SparseVector> vectors, int featureCount, int count) {
        int[] groups = new int[vectors.size()];
        Arrays.fill(groups, NONE);
        float[] centers = firstCenters(vectors, featureCount, count);
        for (int round = 0; round < MAX_ROUNDS; round++) {
            int moved = 0;
            for (int i = 0; i < groups.length; i++) {
                int group = closest(vectors.get(i), centers, count);
                if (group != groups[i]) moved++;
                groups[i] = group;
            }
            if (moved * 200L <= groups.length) break; // no more than 0.5% of them: settled
            moveCenters(vectors, groups, centers, count);
        }
        return groups;
    }

    // Centers are kept feature after feature: the value of a feature in a center is at feature * count + center.

    /** Videos as far as possible from each other (k-means++): one unlike the chosen ones has more chances. */
    private static float[] firstCenters(List<SparseVector> vectors, int featureCount, int count) {
        Random random = new Random(1);
        float[] centers = new float[featureCount * count];
        // how unlike the closest center each vector is, 0 for one without features
        double[] distances = new double[vectors.size()];
        for (int i = 0; i < distances.length; i++) distances[i] = vectors.get(i).features.length > 0 ? 1 : 0;
        for (int center = 0; center < count; center++) {
            int chosen = draw(distances, random);
            if (chosen < 0) break; // every video is a center, or the same as one
            SparseVector vector = vectors.get(chosen);
            for (int f = 0; f < vector.features.length; f++)
                centers[vector.features[f] * count + center] = vector.values[f];
            for (int i = 0; i < distances.length; i++) {
                SparseVector other = vectors.get(i);
                double similarity = 0;
                for (int f = 0; f < other.features.length; f++)
                    similarity += other.values[f] * centers[other.features[f] * count + center];
                distances[i] = Math.min(distances[i], similarity > 0.9999 ? 0 : 1 - similarity);
            }
        }
        return centers;
    }

    /** @return an index drawn with these chances, or -1 if there is none */
    private static int draw(double[] chances, Random random) {
        double sum = 0;
        for (double chance : chances) sum += chance;
        double left = random.nextDouble() * sum;
        int last = -1;
        for (int i = 0; i < chances.length; i++) {
            if (chances[i] <= 0) continue;
            last = i;
            left -= chances[i];
            if (left < 0) break;
        }
        return last;
    }

    private static int closest(SparseVector vector, float[] centers, int count) {
        float[] similarities = new float[count];
        for (int f = 0; f < vector.features.length; f++) {
            int start = vector.features[f] * count;
            float value = vector.values[f];
            for (int center = 0; center < count; center++) similarities[center] += value * centers[start + center];
        }
        int best = NONE;
        for (int center = 0; center < count; center++)
            if (similarities[center] > (best == NONE ? 0 : similarities[best])) best = center;
        return best;
    }

    private static void moveCenters(List<SparseVector> vectors, int[] groups, float[] centers, int count) {
        Arrays.fill(centers, 0);
        for (int i = 0; i < groups.length; i++) {
            if (groups[i] == NONE) continue;
            SparseVector vector = vectors.get(i);
            for (int f = 0; f < vector.features.length; f++)
                centers[vector.features[f] * count + groups[i]] += vector.values[f];
        }
        for (int center = 0; center < count; center++) SparseVector.normalize(centers, center, count);
    }
}
