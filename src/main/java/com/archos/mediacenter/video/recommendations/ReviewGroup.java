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

import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.utils.VideoTagsDb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Videos that are alike and may belong to the same categories, to review together. */
final class ReviewGroup {

    /** The surest first; none for the videos without a suggestion. */
    final List<VideoTagsDb.Category> suggestions;
    /** The surest first. */
    final List<Video> videos;
    /** The paths of the videos a category would be given to. */
    final Set<String> ticked;

    ReviewGroup(List<VideoTagsDb.Category> suggestions, List<Video> videos, Set<String> ticked) {
        this.suggestions = suggestions;
        this.videos = videos;
        this.ticked = ticked;
    }

    /** @return a group of the videos that are not ticked, if there are any */
    List<ReviewGroup> withoutTicked() {
        List<Video> left = getVideos(false);
        return left.isEmpty() ? Collections.emptyList()
                : Collections.singletonList(new ReviewGroup(suggestions, left, new HashSet<>()));
    }

    /**
     * @param settled the categories that were given to its ticked videos or refused for them
     * @return what the group becomes then: they stay for the other suggestions, if there are any
     */
    List<ReviewGroup> withoutSuggestions(Set<Long> settled) {
        List<ReviewGroup> groups = new ArrayList<>();
        List<VideoTagsDb.Category> others = new ArrayList<>(suggestions);
        others.removeIf(category -> settled.contains(category.id));
        if (!others.isEmpty()) groups.add(new ReviewGroup(others, getVideos(true), new HashSet<>(ticked)));
        groups.addAll(withoutTicked());
        return groups;
    }

    private List<Video> getVideos(boolean areTicked) {
        List<Video> found = new ArrayList<>();
        for (Video video : videos) if (ticked.contains(video.getFilePath()) == areTicked) found.add(video);
        return found;
    }
}
