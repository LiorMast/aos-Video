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
 * How alike each video of the library is to the ones of a category, by comparing it with them (VideoLikeness).
 * It reaches every video, when LabelSpreading only reaches the ones linked to those of the category: few, for
 * a category that has a few videos.
 * The numbers were measured, see doc/CATEGORY_SUGGESTIONS.md.
 */
final class CategoryLikeness {

    // comparing with more videos of the category makes it no better
    private static final int MOST_COMPARED = 50;
    // how much being like the refused videos counts, next to being like the ones of the category
    private static final double REFUSED = 0.5;

    private CategoryLikeness() {
    }

    /**
     * @param videos of the category
     * @param refused the ones the user refused the category for
     * @return how alike each video is to those of the category on average, less the more it is like the refused
     * ones: from -0.5 to 1
     */
    static double[] of(VideoLikeness likeness, int[] videos, int[] refused) {
        double[] scores = new double[likeness.size()];
        add(likeness, videos, 1, scores);
        add(likeness, refused, -REFUSED, scores);
        return scores;
    }

    private static void add(VideoLikeness likeness, int[] videos, double weight, double[] scores) {
        // spread over all of them: the ones next to each other were often added together
        float[][] alike = new float[Math.min(videos.length, MOST_COMPARED)][];
        Parallel.forEach(alike.length, i -> alike[i] = likeness.toEvery(videos[(int) ((long) i * videos.length / alike.length)]));
        for (float[] one : alike)
            for (int video = 0; video < scores.length; video++) scores[video] += weight * one[video] / alike.length;
    }
}
