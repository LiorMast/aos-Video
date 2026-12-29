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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Groups of videos to give a category to at once: they share their first suggestion and are alike. Found
 * by label propagation: each video joins the group that most of the videos it is linked to are in, until few
 * still move. The ones that are too big to look through are then cut. The same videos always give the same groups.
 */
final class SuggestionGroups {

    // videos that are less alike are not a reason to be in the same group
    private static final float MIN_LIKENESS = 0.15f;
    // smaller groups of the same category are put together
    private static final int MIN_VIDEOS = 5;
    private static final int MAX_ROUNDS = 20;

    static final class Group {
        /** The first suggestion of all its videos. */
        final int category;
        /** By index, the surest first. */
        final List<Integer> videos;

        Group(int category, List<Integer> videos) {
            this.category = category;
            this.videos = videos;
        }
    }

    private SuggestionGroups() {
    }

    /**
     * @param firsts the first suggestion of each video to group
     * @param links the closest videos of each video of the library
     * @param size how many videos a group has at most
     * @return the groups, the surest first
     */
    static List<Group> group(Map<Integer, Suggestion> firsts, List<Neighbours> links, VideoLikeness likeness, int size) {
        Map<Integer, List<Integer>> byCategory = new TreeMap<>();
        for (Integer video : firsts.keySet())
            byCategory.computeIfAbsent(firsts.get(video).category, category -> new ArrayList<>()).add(video);
        Comparator<Integer> surestFirst = Comparator.<Integer>comparingDouble(video -> -firsts.get(video).confidence)
                .thenComparingInt(video -> video);
        List<Group> groups = new ArrayList<>();
        for (Map.Entry<Integer, List<Integer>> entry : byCategory.entrySet()) {
            Collections.sort(entry.getValue());
            for (List<Integer> videos : split(entry.getValue(), links)) {
                videos.sort(surestFirst);
                for (List<Integer> part : cut(videos, likeness, size)) {
                    part.sort(surestFirst);
                    groups.add(new Group(entry.getKey(), part));
                }
            }
        }
        Map<Group, Double> sure = new HashMap<>();
        for (Group group : groups)
            sure.put(group, group.videos.stream().mapToDouble(video -> firsts.get(video).confidence).average().orElse(0));
        groups.sort(Comparator.comparingDouble(group -> -sure.get(group)));
        return groups;
    }

    /** The same for videos without a suggestion. */
    static List<List<Integer>> group(List<Integer> videos, List<Neighbours> links, VideoLikeness likeness, int size) {
        List<List<Integer>> groups = new ArrayList<>();
        for (List<Integer> group : split(videos, links)) groups.addAll(cut(group, likeness, size));
        return groups;
    }

    /** @return the first video with the ones most like it, the first one that is left with the ones most like it and so on */
    private static List<List<Integer>> cut(List<Integer> videos, VideoLikeness likeness, int size) {
        List<List<Integer>> parts = new ArrayList<>();
        List<Integer> left = new ArrayList<>(videos);
        for (int count = (videos.size() + size - 1) / size; count > 0; count--) {
            int first = left.get(0);
            Map<Integer, Float> alike = new HashMap<>();
            for (int video : left) alike.put(video, video == first ? Float.MAX_VALUE : likeness.between(first, video));
            List<Integer> closest = new ArrayList<>(left);
            closest.sort(Comparator.comparingDouble(video -> -alike.get(video)));
            List<Integer> part = new ArrayList<>(closest.subList(0, (left.size() + count - 1) / count)); // about equal
            left.removeAll(new HashSet<>(part));
            parts.add(part);
        }
        return parts;
    }

    private static Collection<List<Integer>> split(List<Integer> videos, List<Neighbours> links) {
        int[] groups = propagate(link(videos, links));
        Map<Integer, List<Integer>> split = new TreeMap<>();
        for (int i = 0; i < groups.length; i++)
            split.computeIfAbsent(groups[i], group -> new ArrayList<>()).add(videos.get(i));
        List<List<Integer>> parts = new ArrayList<>();
        List<Integer> rest = new ArrayList<>();
        for (List<Integer> part : split.values()) {
            if (part.size() < MIN_VIDEOS) rest.addAll(part);
            else parts.add(part);
        }
        if (!rest.isEmpty()) parts.add(rest);
        return parts;
    }

    /** @return the links between these videos, by their place there, both ways */
    private static List<Map<Integer, Float>> link(List<Integer> videos, List<Neighbours> all) {
        Map<Integer, Integer> places = new HashMap<>();
        List<Map<Integer, Float>> links = new ArrayList<>();
        for (int video : videos) {
            places.put(video, places.size());
            links.add(new TreeMap<>());
        }
        for (int i = 0; i < videos.size(); i++) {
            Neighbours closest = all.get(videos.get(i));
            for (int n = 0; n < closest.videos.length; n++) {
                Integer other = places.get(closest.videos[n]);
                if (other == null || closest.likeness[n] < MIN_LIKENESS) continue;
                links.get(i).put(other, closest.likeness[n]);
                links.get(other).put(i, closest.likeness[n]);
            }
        }
        return links;
    }

    /** @return the group of each video */
    private static int[] propagate(List<Map<Integer, Float>> links) {
        int[] groups = new int[links.size()];
        for (int i = 0; i < groups.length; i++) groups[i] = i;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < groups.length; i++) order.add(i);
        Random random = new Random(1);
        for (int round = 0; round < MAX_ROUNDS; round++) {
            Collections.shuffle(order, random);
            int moved = 0;
            for (int video : order) {
                int group = strongest(links.get(video), groups, groups[video]);
                if (group == groups[video]) continue;
                groups[video] = group;
                moved++;
            }
            if (moved * 200L <= groups.length) break; // no more than 0.5% of them: settled
        }
        return groups;
    }

    /** @return the group that most of its links lead to, the present one if none has more */
    private static int strongest(Map<Integer, Float> links, int[] groups, int present) {
        Map<Integer, Double> sums = new TreeMap<>();
        for (Map.Entry<Integer, Float> link : links.entrySet())
            sums.merge(groups[link.getKey()], (double) link.getValue(), Double::sum);
        int best = present;
        double most = sums.getOrDefault(present, 0.0) + 1e-9;
        for (Map.Entry<Integer, Double> sum : sums.entrySet()) {
            if (sum.getValue() <= most) continue;
            most = sum.getValue();
            best = sum.getKey();
        }
        return best;
    }
}
