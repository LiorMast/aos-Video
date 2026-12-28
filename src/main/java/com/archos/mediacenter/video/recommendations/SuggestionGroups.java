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
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Groups of videos to give a category to at once: they share their first suggestion and are alike. Found
 * by label propagation: each video joins the group that the videos most like it are in, until few still
 * move. The same videos always give the same groups.
 */
final class SuggestionGroups {

    private static final int LINKS = 10;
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
     * @return the groups, the ones with the most and surest videos first
     */
    static List<Group> group(Map<Integer, Suggestion> firsts, VideoLikeness likeness) {
        Map<Integer, List<Integer>> byCategory = new TreeMap<>();
        for (Integer video : firsts.keySet())
            byCategory.computeIfAbsent(firsts.get(video).category, category -> new ArrayList<>()).add(video);
        Comparator<Integer> surestFirst = Comparator.<Integer>comparingDouble(video -> -firsts.get(video).confidence)
                .thenComparingInt(video -> video);
        List<Group> groups = new ArrayList<>();
        for (Map.Entry<Integer, List<Integer>> entry : byCategory.entrySet()) {
            Collections.sort(entry.getValue());
            for (List<Integer> videos : split(entry.getValue(), likeness)) {
                videos.sort(surestFirst);
                groups.add(new Group(entry.getKey(), videos));
            }
        }
        Map<Group, Double> sums = new HashMap<>();
        for (Group group : groups) {
            double sum = 0;
            for (int video : group.videos) sum += firsts.get(video).confidence;
            sums.put(group, sum);
        }
        groups.sort(Comparator.comparingDouble(group -> -sums.get(group)));
        return groups;
    }

    private static Collection<List<Integer>> split(List<Integer> videos, VideoLikeness likeness) {
        int[] groups = propagate(link(videos, likeness));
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

    private static Neighbours closest(int video, List<Integer> videos, VideoLikeness likeness) {
        float[] all = new float[videos.size()];
        List<Integer> closest = new ArrayList<>();
        for (int other = 0; other < all.length; other++) {
            if (other == video) continue;
            all[other] = likeness.between(videos.get(video), videos.get(other));
            if (all[other] > MIN_LIKENESS) closest.add(other);
        }
        closest.sort(Comparator.comparingDouble(other -> -all[other]));
        int count = Math.min(LINKS, closest.size());
        int[] found = new int[count];
        float[] how = new float[count];
        for (int i = 0; i < count; i++) {
            found[i] = closest.get(i);
            how[i] = all[found[i]];
        }
        return new Neighbours(found, how);
    }

    /** @return the closest videos of each one among these, by their place there, with how alike they are, both ways */
    private static List<Map<Integer, Float>> link(List<Integer> videos, VideoLikeness likeness) {
        Neighbours[] closest = new Neighbours[videos.size()];
        Parallel.forEach(closest.length, i -> closest[i] = closest(i, videos, likeness));
        List<Map<Integer, Float>> links = new ArrayList<>();
        for (int i = 0; i < closest.length; i++) links.add(new TreeMap<>());
        for (int i = 0; i < closest.length; i++) {
            for (int n = 0; n < closest[i].videos.length; n++) {
                links.get(i).put(closest[i].videos[n], closest[i].likeness[n]);
                links.get(closest[i].videos[n]).put(i, closest[i].likeness[n]);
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
