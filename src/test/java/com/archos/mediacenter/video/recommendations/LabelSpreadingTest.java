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

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LabelSpreadingTest {

    private static final int[] NONE = {};
    private static final int A = 0;
    private static final int B = 1;

    private static Neighbours to(int video, float likeness) {
        return new Neighbours(new int[]{video}, new float[]{likeness});
    }

    private static final Neighbours NOTHING = new Neighbours(new int[0], new float[0]);

    private static LabelSpreading spread(List<Neighbours> links, int[][] categories, int count) {
        return new LabelSpreading(links, categories, new int[categories.length][0], count);
    }

    // 0 (A) - 1 - 2, and 3 (B) alone
    private static LabelSpreading chain() {
        return spread(List.of(to(1, 1), to(2, 1), NOTHING, NOTHING), new int[][]{{A}, NONE, NONE, {B}}, 2);
    }

    @Test
    public void aCategoryReachesTheNeighbourAndTheNeighboursNeighbour() {
        // worked out by hand: after 5 rounds 0.2041 of A reached 1, and 0.05568 reached 2; each category
        // is on half of the categorized videos
        LabelSpreading spreading = chain();
        assertArrayEquals(new float[]{0.9016f, 0.0984f}, spreading.confidences(1), 0.0005f);
        assertArrayEquals(new float[]{0.7634f, 0.2366f}, spreading.confidences(2), 0.0005f);
    }

    @Test
    public void aLinkCountsBothWaysHoweverManyTimesItIsGiven() {
        LabelSpreading both = spread(List.of(to(1, 1),
                new Neighbours(new int[]{0, 2}, new float[]{1, 1}), to(1, 1), NOTHING),
                new int[][]{{A}, NONE, NONE, {B}}, 2);
        assertArrayEquals(chain().confidences(1), both.confidences(1), 1e-6f);
        assertArrayEquals(chain().confidences(2), both.confidences(2), 1e-6f);
    }

    @Test
    public void theMoreAlikeNeighbourCountsMore() {
        LabelSpreading spreading = spread(List.of(
                new Neighbours(new int[]{1, 2}, new float[]{0.6f, 0.2f}), NOTHING, NOTHING),
                new int[][]{NONE, {A}, {B}}, 2);
        float[] confidences = spreading.confidences(0);
        assertTrue(confidences[A] > confidences[B]);
        assertTrue(confidences[B] > 0);
    }

    @Test
    public void nothingIsSuggestedWithoutACategorizedVideoInReach() {
        LabelSpreading spreading = spread(List.of(to(1, 1), NOTHING, NOTHING, NOTHING),
                new int[][]{NONE, NONE, NONE, {A}}, 1);
        assertArrayEquals("linked to one without categories", new float[]{0}, spreading.confidences(0), 0);
        assertArrayEquals("no link at all", new float[]{0}, spreading.confidences(2), 0);
    }

    @Test
    public void theCategoriesOfAVideoAreNotSuggestedToItNorCountedForIt() {
        // 0 has A: what comes back to it from its neighbours is 0.05568 of A, none of B, so B would get
        // 0.2366; A and B were never together, which is a little less than by chance: 0.2323
        assertArrayEquals(new float[]{0, 0.2323f}, chain().confidences(0), 0.0005f);
    }

    @Test
    public void categoriesThatOftenGoWithTheOnesOfTheVideoMoveUp() {
        // 0 has A and is linked to one video with B and one with C; elsewhere A comes with B, never with C
        int c = 2;
        List<Neighbours> links = new ArrayList<>(List.of(
                new Neighbours(new int[]{1, 2}, new float[]{0.5f, 0.5f}), NOTHING, NOTHING));
        int[][] categories = new int[43][];
        categories[0] = new int[]{A};
        categories[1] = new int[]{B};
        categories[2] = new int[]{c};
        for (int i = 3; i < 43; i++) {
            links.add(NOTHING);
            categories[i] = i % 2 == 0 ? new int[]{A, B} : new int[]{c};
        }
        float[] confidences = spread(links, categories, 3).confidences(0);
        assertEquals(0, confidences[A], 0);
        assertTrue(confidences[B] + " and " + confidences[c], confidences[B] > confidences[c] + 0.05);
    }

    // 0 (A, B) - 1 - 2, 4 more videos with A and one more with B, all alone, and what 2 and the last one refused
    private static float[] confidencesOfOne(int[] second, int[] last) {
        List<Neighbours> links = new ArrayList<>(List.of(to(1, 1), to(2, 1), NOTHING));
        for (int i = 0; i < 5; i++) links.add(NOTHING);
        return new LabelSpreading(links, new int[][]{{A, B}, NONE, NONE, {A}, {A}, {A}, {A}, {B}},
                new int[][]{NONE, NONE, second, NONE, NONE, NONE, NONE, last}, 2).confidences(1);
    }

    @Test
    public void aRefusedCategoryIsLessLikelyForTheVideosLikeThatOneOnly() {
        float[] before = confidencesOfOne(NONE, NONE);
        float[] near = confidencesOfOne(new int[]{A}, NONE);
        float[] far = confidencesOfOne(NONE, new int[]{A});
        assertTrue("next to the video", near[A] < far[A] / 2);
        assertEquals("everywhere a little: 5 videos have it, 1 refusal counts as 2", before[A] * 5 / 7, far[A], 1e-6);
        assertEquals("the other category stays as it is", before[B], near[B], 0);
        assertEquals(before[B], far[B], 0);
        assertTrue(near[A] >= 0);
    }

    @Test
    public void aCategoryThatOnlyRefusalsReachIsNotSuggested() {
        // 0 (B) - 1 - 2, which refused A
        LabelSpreading spreading = new LabelSpreading(List.of(to(1, 1), to(2, 1), NOTHING, NOTHING),
                new int[][]{{B}, NONE, NONE, {A}}, new int[][]{NONE, NONE, {A}, NONE}, 2);
        assertEquals(0, spreading.confidences(1)[A], 0);
        assertTrue(spreading.confidences(1)[B] > 0.5);
    }

    @Test
    public void aCategoryWithoutVideosThatWasRefusedIsNoProblem() {
        LabelSpreading spreading = new LabelSpreading(List.of(to(1, 1), NOTHING), new int[][]{{A}, NONE},
                new int[][]{NONE, {B}}, 2);
        assertEquals(0, spreading.confidences(1)[B], 0);
        assertTrue(spreading.confidences(1)[A] > 0.5);
    }

    @Test
    public void aLibraryWithoutCategoriesHasNoSuggestion() {
        LabelSpreading spreading = spread(List.of(to(1, 1), NOTHING), new int[][]{NONE, NONE}, 2);
        assertArrayEquals(new float[]{0, 0}, spreading.confidences(0), 0);
    }
}
