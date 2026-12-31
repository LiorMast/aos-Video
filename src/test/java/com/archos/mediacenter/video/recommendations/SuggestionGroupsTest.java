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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SuggestionGroupsTest {

    private static final int TRIPS = 0;
    private static final int SPORT = 1;

    private final List<VideoLikeness.Features> mVideos = new ArrayList<>();
    private final Map<Integer, Suggestion> mFirsts = new LinkedHashMap<>();

    private void add(String words, int count, int category, float confidence) {
        for (int i = 0; i < count; i++) {
            int video = mVideos.size();
            mFirsts.put(video, new Suggestion(category, confidence));
            mVideos.add(new VideoLikeness.Features("/v/" + words + " " + video + ".mp4", 0, 0, 0, 0, null, null, null, null));
        }
    }

    private List<SuggestionGroups.Group> group() {
        return group(1000);
    }

    private List<SuggestionGroups.Group> group(int size) {
        VideoLikeness likeness = new VideoLikeness(mVideos);
        return SuggestionGroups.group(mFirsts, links(likeness), likeness, size);
    }

    private static List<Neighbours> links(VideoLikeness likeness) {
        return IntStream.range(0, likeness.size()).mapToObj(video -> likeness.closest(video, 15)).collect(Collectors.toList());
    }

    private static List<Integer> sizes(List<SuggestionGroups.Group> groups) {
        return groups.stream().map(group -> group.videos.size()).collect(Collectors.toList());
    }

    @Test
    public void videosThatAreAlikeAndShareTheirFirstSuggestionAreAGroup() {
        add("rome colosseum", 8, TRIPS, 0.6f);
        add("paris louvre", 7, TRIPS, 0.6f);
        add("rome colosseum", 6, SPORT, 0.6f);
        List<SuggestionGroups.Group> groups = group();
        assertEquals(3, groups.size());
        assertEquals(videos(0, 8), new HashSet<>(groups.get(0).videos));
        assertEquals(videos(8, 15), new HashSet<>(groups.get(1).videos));
        assertEquals(videos(15, 21), new HashSet<>(groups.get(2).videos));
        assertEquals(TRIPS, groups.get(1).category);
        assertEquals(SPORT, groups.get(2).category);
    }

    @Test
    public void theFewVideosLeftOfACategoryAreOneGroup() {
        add("rome colosseum", 6, TRIPS, 0.6f);
        add("oslo opera", 2, TRIPS, 0.5f);
        add("lisbon tram", 3, TRIPS, 0.4f);
        add("tennis", 1, SPORT, 0.4f);
        List<SuggestionGroups.Group> groups = group();
        assertEquals(3, groups.size());
        assertEquals(videos(0, 6), new HashSet<>(groups.get(0).videos));
        assertEquals(videos(6, 11), new HashSet<>(groups.get(1).videos));
        assertEquals(videos(11, 12), new HashSet<>(groups.get(2).videos));
    }

    @Test
    public void aGroupThatIsTooBigIsCutInAboutEqualParts() {
        add("rome colosseum", 11, TRIPS, 0.6f);
        assertEquals(List.of(11), sizes(group(11)));
        assertEquals("not 10 and 1", List.of(6, 5), sizes(group(10)));
        assertEquals(List.of(2, 2, 2, 2, 2, 1), sizes(group(2)));
        Set<Integer> all = new HashSet<>();
        for (SuggestionGroups.Group group : group(4))
            for (int video : group.videos) assertTrue("in one group only", all.add(video));
        assertEquals("every video is in a group", mFirsts.keySet(), all);
    }

    @Test
    public void thePartsAreTheSurestVideoAndTheOnesMostLikeIt() {
        for (int i = 0; i < 4; i++) {
            add("rome colosseum trip day", 1, TRIPS, 0.9f - i * 0.1f);
            add("rome colosseum trip night", 1, TRIPS, 0.85f - i * 0.1f);
        }
        assertEquals("they are alike", 1, group().size());
        List<SuggestionGroups.Group> groups = group(4);
        assertEquals(List.of(List.of(0, 2, 4, 6), List.of(1, 3, 5, 7)), List.of(groups.get(0).videos, groups.get(1).videos));
    }

    @Test
    public void videosWithoutASuggestionAreGroupedTheSameWay() {
        add("rome colosseum", 6, TRIPS, 0);
        add("tennis final", 5, TRIPS, 0);
        VideoLikeness likeness = new VideoLikeness(mVideos);
        List<List<Integer>> groups = SuggestionGroups.group(new ArrayList<>(mFirsts.keySet()), links(likeness), likeness, 5);
        assertEquals(3, groups.size());
        assertEquals(videos(0, 6), Stream.of(groups.get(0), groups.get(1)).flatMap(List::stream).collect(Collectors.toSet()));
        assertEquals(videos(6, 11), new HashSet<>(groups.get(2)));
    }

    @Test
    public void sureGroupsComeFirstHoweverSmallAndSureVideosFirstInThem() {
        add("rome colosseum", 40, TRIPS, 0.4f);
        add("tennis final", 5, SPORT, 0.9f);
        add("tennis final", 1, SPORT, 0.95f);
        List<SuggestionGroups.Group> groups = group();
        assertEquals(SPORT, groups.get(0).category);
        assertEquals(45, (int) groups.get(0).videos.get(0));
        assertEquals(TRIPS, groups.get(1).category);
    }

    @Test
    public void groupingAgainGivesTheSameGroups() {
        String[] words = {"rome trip", "rome food", "paris trip", "paris food", "oslo", "trip food"};
        for (int i = 0; i < 60; i++) add(words[i * 7 % 6], 1, i % 2, 0.3f + i % 5 * 0.1f);
        List<SuggestionGroups.Group> groups = group(7);
        List<SuggestionGroups.Group> again = group(7);
        Set<Integer> all = new HashSet<>();
        assertEquals(groups.size(), again.size());
        for (int i = 0; i < groups.size(); i++) {
            assertEquals(groups.get(i).videos, again.get(i).videos);
            for (int video : groups.get(i).videos) assertTrue("in one group only", all.add(video));
        }
        assertEquals("every video is in a group", mFirsts.keySet(), all);
    }

    private static Set<Integer> videos(int from, int to) {
        Set<Integer> videos = new HashSet<>();
        for (int i = from; i < to; i++) videos.add(i);
        return videos;
    }
}
