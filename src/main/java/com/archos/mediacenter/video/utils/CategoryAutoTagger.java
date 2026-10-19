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

package com.archos.mediacenter.video.utils;

import android.content.Context;
import android.database.Cursor;

import com.archos.mediaprovider.video.VideoStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Puts library videos in the categories whose name their file name contains (CategoryNameMatcher),
 * leaving out the videos the user took a category off.
 */
public final class CategoryAutoTagger {

    private CategoryAutoTagger() {
    }

    /** @return how many videos were added to a category */
    public static int syncPaths(Context context, Iterable<String> paths) {
        List<VideoTagsDb.Category> categories = VideoTagsDb.INSTANCE.getAllCategories(context);
        if (categories.isEmpty()) return 0;
        Map<Long, List<String>> matches = new HashMap<>();
        for (String path : paths) {
            if (path == null) continue;
            for (VideoTagsDb.Category category : categories) {
                if (CategoryNameMatcher.matches(category.name, path)) {
                    List<String> list = matches.get(category.id);
                    if (list == null) matches.put(category.id, list = new ArrayList<>());
                    list.add(path);
                }
            }
        }
        return VideoTagsDb.INSTANCE.addNameMatches(context, matches);
    }

    public static int syncVideo(Context context, String path) {
        return syncPaths(context, Collections.singletonList(path));
    }

    /** Goes through the whole library: not on the main thread. */
    public static int syncLibrary(Context context) {
        if (VideoTagsDb.INSTANCE.getAllCategories(context).isEmpty()) return 0;
        List<String> paths = new ArrayList<>();
        try (Cursor c = context.getContentResolver().query(VideoStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{VideoStore.MediaColumns.DATA}, null, null, null)) {
            while (c != null && c.moveToNext()) paths.add(c.getString(0));
        }
        return syncPaths(context, paths);
    }
}
