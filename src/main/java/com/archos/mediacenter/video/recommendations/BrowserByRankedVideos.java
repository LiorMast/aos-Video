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
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.BrowserByIndexedVideos.BrowserWithTagsFilter;
import com.archos.mediaprovider.video.VideoStore;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Library videos the app chose, the best first, on a page like the ones of the libraries. They are found once,
 * and again only when the user changes the filter: one that is watched or tagged meanwhile keeps its place.
 */
abstract class BrowserByRankedVideos extends BrowserWithTagsFilter {

    private static final int MAX_VIDEOS = 200;

    /** Finds the videos of the page, in the background. */
    interface Ranker {
        /**
         * @param filter the condition of the videos the page keeps, on the media library's video table
         * @return the ids of the best ones, the best first, at most limit
         */
        List<Long> rank(Context context, String filter, int limit);

        /** @return the ones of these ids that still belong on the page, in the same order */
        default List<Long> keep(Context context, List<Long> ids) {
            return ids;
        }
    }

    /** The videos found for a filter, each in its place. */
    static final class Ranking implements Source {
        private final Ranker mRanker;
        private final boolean mHideWatched;
        // null until they are found
        private Set<Long> mIds;

        private Ranking(Ranker ranker, boolean hideWatched) {
            mRanker = ranker;
            mHideWatched = hideWatched;
        }

        @Override
        public Videos find(Context context, String filter) {
            List<Long> ids;
            synchronized (this) {
                if (mIds == null) mIds = new LinkedHashSet<>(mRanker.rank(context, filter, MAX_VIDEOS));
                ids = new ArrayList<>(mIds);
            }
            ids = mRanker.keep(context, ids);
            return new Videos(VideoStore.Video.VideoColumns._ID + " IN (" + TextUtils.join(",", ids) + ")", null, ids);
        }

        /**
         * Looks for the best videos again, in the background, and puts the ones that are not there yet at the end.
         * @return whether there are any
         */
        boolean findMore(Context context, Conditions conditions) {
            List<Long> found = mRanker.rank(context, conditions.toSelection(context), MAX_VIDEOS);
            synchronized (this) {
                return mIds != null && mIds.addAll(found);
            }
        }
    }

    private Ranking mRanking;

    protected abstract Ranker createRanker();

    @Override
    protected final Ranking getSource() {
        if (mRanking == null || mRanking.mHideWatched != mHideWatched) mRanking = new Ranking(createRanker(), mHideWatched);
        return mRanking;
    }

    @Override
    protected void onFilterChanged() {
        mRanking = null;
        super.onFilterChanged();
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        loading(); // the first time takes seconds
    }

    @Override
    public final int getEmptyMessage() {
        return isFiltered() ? R.string.video_library_no_filter_match : getNoneMessage();
    }

    /** @return what to tell when there is no video and no filter is on */
    protected abstract int getNoneMessage();

    @Override
    public final boolean showEmptyViewButton() {
        return false;
    }
}
