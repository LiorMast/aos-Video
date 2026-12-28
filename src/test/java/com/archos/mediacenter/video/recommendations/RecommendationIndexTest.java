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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class RecommendationIndexTest {

    private static final long COMMON = 1;
    private static final long RARE = 2;
    private static final Weights DEFAULT = new Weights(45, 30, 25);

    private final List<RecommendationIndex.Item> mVideos = new ArrayList<>();
    private final WatchingHabits mHabits = new WatchingHabits();
    private Map<Long, Integer> mGroups = Collections.emptyMap();

    // a video whose name shares no word with the others, unless given one
    private void video(long id, String name, Long... categories) {
        mVideos.add(new RecommendationIndex.Item(id, "smb://nas/videos/" + name, Arrays.asList(categories)));
    }

    private List<Long> rank(long id, Weights weights, int limit) {
        for (RecommendationIndex.Item video : mVideos)
            if (video.id == id)
                return new RecommendationIndex(mVideos).rank(video, mHabits, mGroups, weights, limit);
        throw new IllegalArgumentException();
    }

    private List<Long> rank(long id) {
        return rank(id, DEFAULT, 100);
    }

    @Test
    public void aRareCategoryCountsMoreThanACommonOne() {
        video(1, "a.mkv", COMMON, RARE);
        video(2, "b.mkv", COMMON);
        video(3, "c.mkv", RARE);
        for (long id = 4; id < 20; id++) video(id, "d.mkv", COMMON);
        assertEquals(3L, (long) rank(1).get(0));
        assertTrue(rank(1).contains(2L));
    }

    @Test
    public void videosWithoutCategoriesMatchByName() {
        video(1, "Kayaking.Norway.mkv");
        video(2, "Kayaking_Sweden.mkv");
        video(3, "Baking bread.mkv");
        assertEquals(Collections.singletonList(2L), rank(1));
    }

    @Test
    public void namesMatchInAnyFormOfAWordAndWhateverItsNumber() {
        video(1, "lesson12.mp4");
        video(2, "Lessons 13.mkv");
        assertEquals(Collections.singletonList(2L), rank(1));
    }

    @Test
    public void extensionsFoldersAndNumbersAreNotWords() {
        video(1, "first 1080p.webm");
        video(2, "second 1080p.webm");
        assertEquals(Collections.emptyList(), rank(1));
    }

    @Test
    public void aRemoteNameIsReadDecoded() {
        video(1, "Caf%C3%A9%20tour.mkv");
        mVideos.add(new RecommendationIndex.Item(2, "/storage/emulated/0/Movies/Café.mkv", Collections.emptyList()));
        assertEquals(Collections.singletonList(2L), rank(1));
    }

    @Test
    public void aVideoIsNeverRecommendedForItself() {
        video(1, "a.mkv", RARE);
        video(2, "b.mkv", RARE);
        assertEquals(Collections.singletonList(2L), rank(1));
        assertEquals(Collections.singletonList(1L), rank(2));
    }

    @Test
    public void aVideoSharingNothingIsNotRecommendedHoweverMuchItsGroupIsWatched() {
        video(1, "a.mkv", COMMON);
        video(2, "b.mkv", COMMON);
        video(3, "c.mkv", RARE);
        mGroups = groups(3, 1, 2);
        mHabits.addWatched(3, 50);
        assertEquals(Collections.singletonList(2L), rank(1));
    }

    @Test
    public void aWeightOfZeroLeavesItsPartOut() {
        video(1, "kayak.mkv", RARE);
        video(2, "other.mkv", RARE);
        video(3, "kayak two.mkv");
        assertEquals(Collections.singletonList(3L), rank(1, new Weights(0, 30, 25), 100));
        assertEquals(Collections.singletonList(2L), rank(1, new Weights(45, 0, 25), 100));
        assertEquals(new HashSet<>(Arrays.asList(2L, 3L)), new HashSet<>(rank(1, new Weights(45, 30, 0), 100)));
    }

    @Test
    public void theBiggerWeightDecides() {
        video(1, "kayak.mkv", RARE);
        video(2, "other.mkv", RARE);
        video(3, "kayak.mkv");
        assertEquals(Arrays.asList(2L, 3L), rank(1, new Weights(60, 40, 0), 100));
        assertEquals(Arrays.asList(3L, 2L), rank(1, new Weights(40, 60, 0), 100));
    }

    @Test
    public void nothingIsRecommendedWhenEveryWeightIsZero() {
        video(1, "a.mkv", RARE);
        video(2, "b.mkv", RARE);
        assertEquals(Collections.emptyList(), rank(1, new Weights(0, 0, 0), 100));
    }

    @Test
    public void theGroupsWatchedMostComeFirstAmongEqualMatches() {
        video(1, "a.mkv", COMMON);
        for (long id = 2; id < 12; id++) video(id, "b.mkv", COMMON);
        mGroups = new HashMap<>();
        for (long id = 2; id < 12; id++) mGroups.put(id, id % 2 == 0 ? 0 : 1);
        mHabits.addWatched(11, 3);
        List<Long> ranked = rank(1);
        // 3, 5, 7 and 9 are in the group of the watched one, which itself comes after the unwatched ones
        assertEquals(new HashSet<>(Arrays.asList(3L, 5L, 7L, 9L)), new HashSet<>(ranked.subList(0, 4)));
        assertEquals(11L, (long) ranked.get(9));
    }

    @Test
    public void aLikedVideoRaisesItsGroupMoreThanAPlayedOne() {
        video(1, "a.mkv", COMMON);
        for (long id = 2; id < 8; id++) video(id, "b.mkv", COMMON);
        mGroups = new HashMap<>();
        for (long id = 2; id < 8; id++) mGroups.put(id, id < 5 ? 0 : 1);
        mHabits.addWatched(2, 0);
        mHabits.addLiked(5);
        assertEquals(new HashSet<>(Arrays.asList(5L, 6L, 7L)), new HashSet<>(rank(1).subList(0, 3)));
    }

    @Test
    public void unwatchedVideosComeBeforeBetterWatchedOnes() {
        video(1, "kayak.mkv", COMMON, RARE);
        video(2, "kayak.mkv", COMMON, RARE);
        video(3, "other.mkv", COMMON);
        mHabits.addWatched(2, 1);
        assertEquals(Arrays.asList(3L, 2L), rank(1));
    }

    @Test
    public void equalMatchesKeepTheirOrderButNotTheSameForEveryVideo() {
        for (long id = 1; id < 40; id++) video(id, "a.mkv", COMMON);
        assertEquals(rank(1), rank(1));
        List<Long> first = new ArrayList<>(rank(1));
        List<Long> second = new ArrayList<>(rank(2));
        first.remove(2L);
        second.remove(1L);
        assertEquals(new HashSet<>(first), new HashSet<>(second));
        assertNotEquals(first, second);
    }

    @Test
    public void noMoreThanTheLimitAreGivenTheBestOnes() {
        for (long id = 1; id < 40; id++) video(id, "a.mkv", COMMON);
        assertEquals(rank(1).subList(0, 5), rank(1, DEFAULT, 5));
    }

    @Test
    public void theCategoriesOfTheVideoAreTheOnesItHasNow() {
        video(1, "a.mkv");
        video(2, "b.mkv", RARE);
        video(3, "c.mkv", RARE);
        RecommendationIndex index = new RecommendationIndex(mVideos);
        RecommendationIndex.Item now = new RecommendationIndex.Item(1, "smb://nas/videos/a.mkv", Collections.singletonList(RARE));
        assertEquals(new HashSet<>(Arrays.asList(2L, 3L)),
                new HashSet<>(index.rank(now, mHabits, mGroups, DEFAULT, 100)));
    }

    @Test
    public void aLibraryOfNoneOrOneVideoHasNoRecommendation() {
        RecommendationIndex.Item alone = new RecommendationIndex.Item(1, "/a.mkv", Collections.singletonList(RARE));
        assertTrue(new RecommendationIndex(Collections.emptyList()).rank(alone, mHabits, mGroups, DEFAULT, 10).isEmpty());
        assertTrue(new RecommendationIndex(Collections.singletonList(alone)).rank(alone, mHabits, mGroups, DEFAULT, 10).isEmpty());
    }

    @Test
    public void videosAlikeAreGroupedTogether() {
        for (long id = 0; id < 40; id++)
            video(id + 1, id % 2 == 0 ? "kayak.mkv" : "bread.mkv", id % 2 == 0 ? COMMON : RARE);
        video(100, "1234.mkv");
        Map<Long, Integer> groups = new RecommendationIndex(mVideos).group();
        assertEquals(groups.get(1L), groups.get(3L));
        assertNotEquals(groups.get(1L), groups.get(2L));
        assertFalse(groups.containsKey(100L));
    }

    // the group of videos 1, 2, 3...
    private static Map<Long, Integer> groups(int... groups) {
        Map<Long, Integer> byId = new HashMap<>();
        for (int i = 0; i < groups.length; i++) byId.put(i + 1L, groups[i]);
        return byId;
    }
}
