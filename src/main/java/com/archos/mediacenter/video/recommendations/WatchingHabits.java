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

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Which videos were watched and liked, and which groups of videos (VideoGroups) that makes the favorite ones. */
public final class WatchingHabits {

    private static final double LIKE = 2;
    // counts as that many unwatched videos in every group, or a group of two with one watched would lead
    private static final int UNWATCHED_IN_ADVANCE = 20;

    private final Set<Long> mWatched = new HashSet<>();
    private final Map<Long, Double> mInterest = new HashMap<>();

    /** @param watchCount how many times it was watched, 0 if that was not counted */
    public void addWatched(long videoId, int watchCount) {
        mWatched.add(videoId);
        mInterest.merge(videoId, 1 + Math.log1p(watchCount), Double::sum);
    }

    public void addLiked(long videoId) {
        mInterest.merge(videoId, LIKE, Double::sum);
    }

    boolean isWatched(long videoId) {
        return mWatched.contains(videoId);
    }

    /**
     * @param groups the group of each video, by id
     * @return how much each group is watched and liked for its size, 1 for the favorite one
     */
    Map<Integer, Double> tasteByGroup(Map<Long, Integer> groups) {
        Map<Integer, Double> tastes = new HashMap<>();
        for (Map.Entry<Long, Double> interest : mInterest.entrySet()) {
            Integer group = groups.get(interest.getKey());
            if (group != null) tastes.merge(group, interest.getValue(), Double::sum);
        }
        if (tastes.isEmpty()) return tastes;
        Map<Integer, Integer> sizes = new HashMap<>();
        for (Integer group : groups.values()) sizes.merge(group, 1, Integer::sum);
        tastes.replaceAll((group, interest) -> interest / (sizes.get(group) + UNWATCHED_IN_ADVANCE));
        double favorite = Collections.max(tastes.values());
        tastes.replaceAll((group, taste) -> taste / favorite);
        return tastes;
    }
}
