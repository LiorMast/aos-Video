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

/**
 * How sure it is that each video belongs to each category, by label spreading: every video passes the
 * categories it has, and the ones that reached it, on to the videos it is linked to, for a few rounds. A
 * category the user refused for a video spreads the same way, as a minus.
 * The numbers were measured, see doc/CATEGORY_SUGGESTIONS.md.
 */
final class LabelSpreading {

    private static final int ROUNDS = 5;
    // how much of what a video holds comes from its neighbours, the rest being its own categories
    private static final float FROM_NEIGHBOURS = 0.4f;
    // how much the usual share of each category counts, next to what reached the video
    private static final double CAUTION = 0.05;
    // how much the categories a video has tell of its other ones, by how often they go together
    private static final double OWN_CATEGORIES = 0.25;
    // as if that many more videos had the category, with the usual share of each other one
    private static final int SMOOTHING = 10;
    // one refusal makes a category less likely everywhere, as much as that many videos in it make it likely
    private static final double REFUSAL = 2;
    private static final float NOTHING = 1e-6f;

    // the categories of each video, by index
    private final int[][] mCategories;
    private final int[][] mRefused;
    private final int mCount;
    // what reached each video of each category, and at mCount, of being categorized at all
    private final float[][] mScores;
    // the share of the categorized videos that have each category
    private final double[] mShares;
    // what is left of the confidence of each category after its refusals
    private final double[] mTrust;
    // [a][b]: the logarithm of how much more often than usual a video having a has b
    private final double[][] mTogether;

    /**
     * @param closest the closest videos of each video; a link counts both ways
     * @param categories the categories of each video, from 0 to count - 1
     * @param refused the ones the user refused for each video, none it has
     */
    LabelSpreading(List<Neighbours> closest, int[][] categories, int[][] refused, int count) {
        mCategories = categories;
        mRefused = refused;
        mCount = count;
        mShares = new double[count];
        mTrust = new double[count];
        mTogether = new double[count][count];
        countCategories();
        mScores = spread(closest);
    }

    private void countCategories() {
        int categorized = 0;
        int[] counts = new int[mCount];
        int[][] together = new int[mCount][mCount];
        for (int[] video : mCategories) {
            if (video.length > 0) categorized++;
            for (int category : video) {
                counts[category]++;
                for (int other : video) together[category][other]++;
            }
        }
        int[] refusals = new int[mCount];
        for (int[] video : mRefused) for (int category : video) refusals[category]++;
        for (int category = 0; category < mCount; category++)
            mTrust[category] = refusals[category] == 0 ? 1 : counts[category] / (counts[category] + REFUSAL * refusals[category]);
        if (categorized == 0) return;
        for (int a = 0; a < mCount; a++) {
            mShares[a] = (double) counts[a] / categorized;
            for (int b = 0; b < mCount; b++) {
                double usual = (counts[b] + 0.5) / categorized;
                double share = (together[a][b] + SMOOTHING * usual) / (counts[a] + SMOOTHING);
                mTogether[a][b] = Math.log(share / usual);
            }
        }
    }

    private float[][] spread(List<Neighbours> closest) {
        int videos = mCategories.length;
        // the links of each video, both ways
        int[] counts = new int[videos];
        for (int video = 0; video < videos; video++) {
            for (int other : closest.get(video).videos) {
                counts[video]++;
                if (!closest.get(other).contains(video)) counts[other]++;
            }
        }
        int[][] linked = new int[videos][];
        float[][] strengths = new float[videos][];
        for (int video = 0; video < videos; video++) {
            linked[video] = new int[counts[video]];
            strengths[video] = new float[counts[video]];
        }
        float[] sums = new float[videos];
        for (int video = 0; video < videos; video++) {
            Neighbours neighbours = closest.get(video);
            for (int i = 0; i < neighbours.videos.length; i++) {
                int other = neighbours.videos[i];
                float strength = neighbours.likeness[i];
                linked[video][--counts[video]] = other;
                strengths[video][counts[video]] = strength;
                sums[video] += strength;
                if (closest.get(other).contains(video)) continue;
                linked[other][--counts[other]] = video;
                strengths[other][counts[other]] = strength;
                sums[other] += strength;
            }
        }
        float[][] scores = new float[videos][mCount + 1];
        for (int video = 0; video < videos; video++) addOwn(video, 1, scores[video]);
        float[][] next = new float[videos][mCount + 1];
        for (int round = 0; round < ROUNDS; round++) {
            float[][] last = scores;
            float[][] reached = next;
            Parallel.forEach(videos, video -> {
                float[] sum = reached[video];
                Arrays.fill(sum, 0);
                for (int i = 0; i < linked[video].length; i++) {
                    int other = linked[video][i];
                    float share = (float) (FROM_NEIGHBOURS * strengths[video][i] / Math.sqrt((double) sums[video] * sums[other]));
                    float[] from = last[other];
                    for (int category = 0; category < sum.length; category++) sum[category] += share * from[category];
                }
                addOwn(video, 1 - FROM_NEIGHBOURS, sum);
            });
            scores = reached;
            next = last;
        }
        // only what the neighbours tell: not that the video is in the categories it is in, or was refused
        for (int video = 0; video < videos; video++) addOwn(video, FROM_NEIGHBOURS - 1, scores[video]);
        return scores;
    }

    private void addOwn(int video, float value, float[] scores) {
        for (int category : mRefused[video]) scores[category] -= value;
        if (mCategories[video].length == 0) return;
        for (int category : mCategories[video]) scores[category] += value;
        scores[mCount] += value;
    }

    /**
     * @return how sure each category is for the video, from 0 to 1. The ones it has get 0, and all of them
     * if no categorized video is in reach.
     */
    float[] confidences(int video) {
        float[] confidences = new float[mCount];
        for (int category = 0; category < mCount; category++)
            confidences[category] = (float) (confidence(video, category) * mTrust[category]);
        for (int category : mCategories[video]) confidences[category] = 0;
        return confidences;
    }

    /**
     * @return how sure the category is for the video, leaving out how often it was refused for others: that
     * lowers it as much for every video, so it tells nothing about which ones belong to the category
     */
    double confidence(int video, int category) {
        float[] scores = mScores[video];
        if (scores[mCount] <= NOTHING) return 0;
        double confidence = Math.max(0, scores[category] + CAUTION * mShares[category]) / (scores[mCount] + CAUTION);
        int[] own = mCategories[video];
        return own.length > 0 ? withOwn(confidence, own, category) : confidence;
    }

    /** Raises or lowers the odds by how often the category goes with the ones the video has. */
    private double withOwn(double confidence, int[] own, int category) {
        double together = 0;
        for (int had : own) together += mTogether[had][category];
        double bounded = Math.min(0.995, Math.max(1e-5, confidence));
        double logOdds = Math.log(bounded / (1 - bounded)) + OWN_CATEGORIES * together / Math.sqrt(own.length);
        return 1 / (1 + Math.exp(-logOdds));
    }
}
