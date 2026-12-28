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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class VideoGroupsTest {

    // a vector of length 1 over these features, all with the same weight
    private static SparseVector vector(int... features) {
        float[] values = new float[features.length];
        Arrays.fill(values, (float) (1 / Math.sqrt(features.length)));
        return new SparseVector(features, values);
    }

    // videos i of three subjects: each has the feature of its subject and one of its own subject's others
    private static List<SparseVector> threeSubjects() {
        List<SparseVector> vectors = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            int subject = i % 3;
            vectors.add(vector(subject * 3, subject * 3 + 1 + (i / 3) % 2));
        }
        return vectors;
    }

    @Test
    public void aGroupNeverMixesSubjectsAndTheSameVideosStayTogether() {
        int[] groups = VideoGroups.group(threeSubjects(), 9, 6);
        for (int i = 0; i < groups.length; i++) {
            assertNotEquals("video " + i, VideoGroups.NONE, groups[i]);
            for (int j = 0; j < i; j++) {
                if (i % 3 != j % 3) assertNotEquals(i + " and " + j, groups[i], groups[j]);
                else if ((i - j) % 6 == 0) assertEquals(i + " and " + j, groups[i], groups[j]);
            }
        }
    }

    @Test
    public void groupingAgainGivesTheSameGroups() {
        assertArrayEquals(VideoGroups.group(threeSubjects(), 9, 5), VideoGroups.group(threeSubjects(), 9, 5));
    }

    @Test
    public void aVideoWithoutFeaturesIsInNoGroup() {
        List<SparseVector> vectors = threeSubjects();
        vectors.add(4, vector());
        int[] groups = VideoGroups.group(vectors, 9, 3);
        assertEquals(VideoGroups.NONE, groups[4]);
        assertNotEquals(VideoGroups.NONE, groups[5]);
    }

    @Test
    public void moreGroupsThanDifferentVideosLeavesNoVideoOut() {
        int[] groups = VideoGroups.group(Arrays.asList(vector(0), vector(0), vector(1)), 2, 10);
        assertEquals(groups[0], groups[1]);
        assertNotEquals(groups[0], groups[2]);
        assertNotEquals(VideoGroups.NONE, groups[2]);
    }

    @Test
    public void anEmptyLibraryHasNoGroups() {
        assertEquals(0, VideoGroups.group(Collections.emptyList(), 0, 3).length);
    }

    @Test
    public void thereAreMoreGroupsInABiggerLibraryUpToALimit() {
        assertEquals(1, VideoGroups.countFor(1));
        assertEquals(10, VideoGroups.countFor(200));
        assertEquals(79, VideoGroups.countFor(12387));
        assertEquals(VideoGroups.MAX_GROUPS, VideoGroups.countFor(1000000));
    }
}
