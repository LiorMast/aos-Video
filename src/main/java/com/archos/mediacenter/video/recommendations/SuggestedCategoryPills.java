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

import android.content.Context;
import android.view.View;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.CategoryPills;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The categories the video of a details page may belong to (CategorySuggestions), each a pill that adds it
 * and has a cross to refuse it.
 */
public final class SuggestedCategoryPills {

    private final ChipGroup mGroup;
    private final Runnable mOnFound;
    private final Runnable mOnAdded;
    // the video they are for, and whether they were asked for since the last stop()
    private String mPath;
    private boolean mAsked;
    private List<VideoTagsDb.Category> mSuggested = Collections.emptyList();
    private Collection<VideoTagsDb.Category> mCategories = Collections.emptyList();
    private Runnable mCancel = () -> { };

    /**
     * @param group with a MaterialComponents theme, for these pills only; gone without any
     * @param onFound called when they show up or change
     * @param onAdded called when the video was given one: the page shows its categories again
     */
    public SuggestedCategoryPills(ChipGroup group, Runnable onFound, Runnable onAdded) {
        mGroup = group;
        mOnFound = onFound;
        mOnAdded = onAdded;
        fill();
    }

    /**
     * Shows the suggested categories the video isn't in. They are looked for once until stop(), so that the
     * other ones stay when one is added.
     * @param path a video of the library (its _data), or null for no suggestion
     * @param categories the ones the video has
     */
    public void show(String path, Collection<VideoTagsDb.Category> categories) {
        if (!Objects.equals(path, mPath)) {
            stop();
            mPath = path;
            mSuggested = Collections.emptyList();
        }
        mCategories = categories;
        fill();
        if (path == null || mAsked) return;
        mAsked = true;
        mCancel = CategorySuggestions.load(mGroup.getContext(), path, suggested -> {
            mSuggested = suggested;
            fill();
            mOnFound.run();
        });
    }

    /** The page is no longer on screen: the ones on their way don't come, and the next show() looks for them again. */
    public void stop() {
        mCancel.run();
        mAsked = false;
    }

    private void refuse(VideoTagsDb.Category category) {
        Context context = mGroup.getContext();
        String path = mPath;
        List<VideoTagsDb.Category> before = mSuggested;
        VideoTagsDb.Undo undo = VideoTagsDb.INSTANCE.refuse(context, Collections.singletonMap(path, Collections.singletonList(category.id)));
        mSuggested = before.stream().filter(suggested -> suggested != category).collect(Collectors.toList());
        fill();
        mOnFound.run();
        Snackbar.make(mGroup, context.getResources().getQuantityString(R.plurals.category_suggestions_refused_one, 1, 1,
                category.name), CategorySuggestionsActivity.UNDO_MS).setAction(R.string.category_suggestions_undo, v -> {
            VideoTagsDb.INSTANCE.undo(context, undo);
            if (!path.equals(mPath)) return;
            mSuggested = before;
            fill();
            mOnFound.run();
        }).show();
    }

    private void fill() {
        Context context = mGroup.getContext();
        mGroup.removeAllViews();
        for (VideoTagsDb.Category category : mSuggested) {
            if (mCategories.stream().anyMatch(had -> had.id == category.id)) continue;
            Chip pill = CategoryPills.add(mGroup, context.getString(R.string.category_suggestions_add, category.name), false,
                    context.getString(R.string.video_tags_pill_add, category.name), v -> {
                        VideoTagsDb.INSTANCE.addToCategory(context, mPath, category.name);
                        mOnAdded.run();
                    });
            CategoryPills.addCross(pill, context.getString(R.string.category_suggestions_refuse_one, category.name),
                    v -> refuse(category));
            CategoryPills.openSettingsOnLongPress(pill, category.id);
        }
        mGroup.setVisibility(mGroup.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }
}
