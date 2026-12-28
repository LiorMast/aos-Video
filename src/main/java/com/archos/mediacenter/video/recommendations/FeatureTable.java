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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One kind of feature of the videos (their categories, or the words of their names): the vector of each
 * video, where a rare feature counts more than a common one (TF-IDF), and the videos having each feature.
 */
final class FeatureTable<K> {

    // the features at least two videos have; the others make no video like another
    private final Map<K, Integer> mFeatures = new HashMap<>();
    private final float[] mRarity;
    private final List<SparseVector> mVectors = new ArrayList<>();
    // by feature: the videos having it, and its value in the vector of each
    private final int[][] mVideos;
    private final float[][] mValues;

    /**
     * @param videos the features of each video, without duplicates
     * @param maxVideos a feature more videos have is ignored
     */
    FeatureTable(List<? extends Collection<K>> videos, int maxVideos) {
        Map<K, Integer> counts = new HashMap<>();
        for (Collection<K> video : videos)
            for (K feature : video) counts.merge(feature, 1, Integer::sum);
        List<Integer> kept = new ArrayList<>();
        for (Map.Entry<K, Integer> count : counts.entrySet()) {
            if (count.getValue() < 2 || count.getValue() > maxVideos) continue;
            mFeatures.put(count.getKey(), kept.size());
            kept.add(count.getValue());
        }
        mRarity = new float[kept.size()];
        mVideos = new int[kept.size()][];
        mValues = new float[kept.size()][];
        for (int f = 0; f < kept.size(); f++) {
            mRarity[f] = (float) Math.log(1 + (double) videos.size() / kept.get(f));
            mVideos[f] = new int[kept.get(f)];
            mValues[f] = new float[kept.get(f)];
        }
        int[] filled = new int[kept.size()];
        for (int video = 0; video < videos.size(); video++) {
            SparseVector vector = vector(videos.get(video));
            mVectors.add(vector);
            for (int i = 0; i < vector.features.length; i++) {
                int feature = vector.features[i];
                mVideos[feature][filled[feature]] = video;
                mValues[feature][filled[feature]++] = vector.values[i];
            }
        }
    }

    int size() {
        return mRarity.length;
    }

    SparseVector get(int video) {
        return mVectors.get(video);
    }

    /** @return the vector of a video having these features, the ones that are not in the table left out */
    SparseVector vector(Collection<K> video) {
        int[] features = new int[video.size()];
        float[] values = new float[features.length];
        int count = 0;
        for (K key : video) {
            Integer feature = mFeatures.get(key);
            if (feature == null) continue;
            features[count] = feature;
            values[count++] = mRarity[feature];
        }
        return new SparseVector(Arrays.copyOf(features, count), Arrays.copyOf(values, count));
    }

    /** @return how alike each video is to that vector, from 0 to 1 */
    float[] similarities(SparseVector vector) {
        float[] similarities = new float[mVectors.size()];
        addSimilarities(vector, 1, similarities);
        return similarities;
    }

    /** Adds how alike each video is to that vector, times the weight, to these sums. */
    void addSimilarities(SparseVector vector, float weight, float[] sums) {
        for (int i = 0; i < vector.features.length; i++) {
            int[] videos = mVideos[vector.features[i]];
            float[] values = mValues[vector.features[i]];
            float value = weight * vector.values[i];
            for (int j = 0; j < videos.length; j++) sums[videos[j]] += value * values[j];
        }
    }
}
