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

    /** @return the videos that are not ticked, or null if there are none */
    ReviewGroup withoutTicked() {
        List<Video> left = new ArrayList<>();
        for (Video video : videos) if (!ticked.contains(video.getFilePath())) left.add(video);
        return left.isEmpty() ? null : new ReviewGroup(suggestions, left, new HashSet<>());
    }
}
