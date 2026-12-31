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
import java.util.stream.IntStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CategoryLikenessTest {

    private static final int[] NONE = {};

    /** @return how alike videos are that only differ by the words of their names */
    private static VideoLikeness named(List<String> names) {
        List<VideoLikeness.Features> videos = new ArrayList<>();
        for (String name : names) videos.add(new VideoLikeness.Features("/videos/" + name + ".mp4", 1, 1, 1, 0, null, null, null, null));
        return new VideoLikeness(videos);
    }

    @Test
    public void theVideosMostLikeTheOnesOfTheCategoryHaveTheMost() {
        VideoLikeness likeness = named(List.of("sail", "harbour", "sail harbour", "sail", "tennis", "tennis"));
        double[] scores = CategoryLikeness.of(likeness, new int[]{0, 1}, NONE);
        assertTrue("like both", scores[2] > scores[3]);
        assertTrue("like one", scores[3] > scores[4]);
        assertEquals("like none, alike", scores[4], scores[5], 0);
    }

    @Test
    public void aRefusedVideoTakesFromTheOnesLikeIt() {
        VideoLikeness likeness = named(List.of("sail harbour", "sail", "harbour", "harbour", "sail", "tennis"));
        double[] before = CategoryLikeness.of(likeness, new int[]{0}, NONE);
        double[] after = CategoryLikeness.of(likeness, new int[]{0}, new int[]{3});
        assertTrue(after[2] < after[1]);
        assertTrue("more than from the others", before[2] - after[2] > before[1] - after[1]);
        assertTrue("but not all: it is like one of the category too", after[2] > after[5]);
    }

    @Test
    public void aCategoryWithoutVideosIsLikeNone() {
        assertArrayEquals(new double[]{0, 0}, CategoryLikeness.of(named(List.of("sail", "sail")), NONE, NONE), 0);
    }

    @Test
    public void bothEndsOfALargeCategoryCountTheSame() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 41; i++) names.add("sail");
        for (int i = 0; i < 41; i++) names.add("tennis");
        // the first and the last video are not in it
        double[] scores = CategoryLikeness.of(named(names), IntStream.range(1, 81).toArray(), NONE);
        assertEquals(scores[0], scores[81], 1e-6);
        assertTrue(scores[0] > 0);
    }
}
