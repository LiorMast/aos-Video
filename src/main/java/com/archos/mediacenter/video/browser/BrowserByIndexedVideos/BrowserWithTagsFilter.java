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

package com.archos.mediacenter.video.browser.BrowserByIndexedVideos;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.view.MenuProvider;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.CursorLoader;
import androidx.loader.content.Loader;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.VideoTagsFilterDrawer;
import com.archos.mediacenter.video.browser.filebrowsing.FolderShuffle;
import com.archos.mediacenter.video.browser.loader.VideosSelectionLoader;
import com.archos.mediacenter.video.utils.CategoryAutoTagger;
import com.archos.mediacenter.video.utils.VideoTagsFilter;
import com.archos.mediaprovider.video.LoaderUtils;

import java.util.List;

/**
 * A list of videos of the media library with a filter drawer (VideoTagsFilterDrawer, at its right), which
 * narrows them to the liked ones, the ones in every one of some categories, the ones in no category or the
 * ones added on some days; with the shuffle, and a multiple selection started by a long press. A page says
 * which videos it has (getSource).
 */
public abstract class BrowserWithTagsFilter extends BrowserByVideoSelection {

    /** Which videos of the media library a page has, before its filter. */
    public static final class Videos {
        final String where;
        final String[] args;
        final List<Long> order;

        /**
         * @param where the condition on the media library's video table
         * @param order the ids in the order the page has by itself (getOwnOrderLabel), or null if it has none
         */
        public Videos(String where, String[] args, List<Long> order) {
            this.where = where;
            this.args = args;
            this.order = order;
        }
    }

    /** Finds the videos of a page in the background, each time it loads. */
    public interface Source {
        /** @param filter the condition of what the page keeps, for a page that has only so many videos */
        Videos find(Context context, String filter);
    }

    private VideoTagsFilter mFilter = new VideoTagsFilter();
    private VideoTagsFilterDrawer mFilterDrawer;

    protected abstract Source getSource();

    /** @return what is under the title while no filter is on, or null */
    protected String getSubtitle() {
        return null;
    }

    protected final boolean isFiltered() {
        return mFilter.isActive();
    }

    @Override
    protected boolean supportsShuffle() {
        return true;
    }

    @Override
    protected boolean selectsOnLongPress() {
        return true;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mFilter = VideoTagsFilter.fromBundle(savedInstanceState != null ? savedInstanceState : getArguments());
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        mFilter.toBundle(state);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View content = super.onCreateView(inflater, container, savedInstanceState);
        mFilterDrawer = VideoTagsFilterDrawer.wrap(this, content, mFilter, this::onFilterChanged);
        mFilterDrawer.showDateAdded();
        return mFilterDrawer.getView();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mFilterDrawer = null;
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(Menu menu, MenuInflater menuInflater) {
                menu.add(Menu.NONE, R.string.video_tags_filter, Menu.NONE, R.string.video_tags_filter)
                        .setIcon(R.drawable.ic_menu_filter)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            }

            @Override
            public boolean onMenuItemSelected(MenuItem item) {
                if (item.getItemId() != R.string.video_tags_filter) return false;
                if (mFilterDrawer != null) mFilterDrawer.open();
                return true;
            }
        }, getViewLifecycleOwner());
    }

    @Override
    public void onResume() {
        // categories may have been deleted on the Category settings screen meanwhile
        if (mFilterDrawer != null) mFilterDrawer.refresh();
        else mFilter.retainExisting(requireContext());
        super.onResume(); // restarts the loader and sets the title
        showSummary();
    }

    @Override
    public void onPause() {
        // the next page has no filter
        VideoTagsFilterDrawer.showSummary(this, null);
        super.onPause();
    }

    private void showSummary() {
        VideoTagsFilterDrawer.showSummary(this, isFiltered() ? mFilter.summary(requireContext()) : getSubtitle());
    }

    /** The page shows what its filter keeps now. */
    protected void onFilterChanged() {
        if (!isAdded()) return;
        LoaderManager.getInstance(this).restartLoader(0, null, this);
        showSummary();
    }

    @Override
    public void onVideoTagsChanged() {
        if (isFiltered()) onFilterChanged();
    }

    /** @return the condition of what the page keeps, to work out in the background */
    protected final Conditions getConditions() {
        return new Conditions(mHideWatched, new VideoTagsFilter(mFilter));
    }

    /** What the page keeps when it is asked for: neither hidden videos, nor watched ones if so chosen, and its filter. */
    protected static final class Conditions {
        private final boolean mHideWatched;
        private final VideoTagsFilter mFilter;

        private Conditions(boolean hideWatched, VideoTagsFilter filter) {
            mHideWatched = hideWatched;
            mFilter = filter;
        }

        /** @return the condition on the media library's video table; not on the main thread */
        public String toSelection(Context context) {
            StringBuilder selection = new StringBuilder("1");
            if (LoaderUtils.mustHideUserHiddenObjects())
                selection.append(" AND ").append(LoaderUtils.HIDE_USER_HIDDEN_FILTER);
            if (mHideWatched)
                selection.append(" AND ").append(LoaderUtils.HIDE_WATCHED_FILTER);
            if (mFilter.isActive()) {
                // videos added to the library since may have a category name in their file name
                if (mFilter.usesCategories()) CategoryAutoTagger.syncLibrary(context);
                selection.append(" AND ").append(mFilter.librarySelection(context));
            }
            return selection.toString();
        }
    }

    @Override
    public Loader<Cursor> onCreateLoader(int id, Bundle args) {
        // same columns, grouping and sort as the other pages showing a set of videos
        CursorLoader template = (CursorLoader) new VideosSelectionLoader(getContext(), "-1",
                isInOwnOrder() ? DEFAULT_SORT : mSortOrder).getV4CursorLoader(true, false);
        return new FilteredVideosLoader(requireContext(), template, getSource(), getConditions(), isInOwnOrder(), shuffleSnapshot());
    }

    /**
     * Finds the videos of the page in the background, then queries the media library like VideosSelectionLoader:
     * with the sort and the columns of the template, and a selection of its own.
     */
    private static final class FilteredVideosLoader extends CursorLoader {
        private final Source mSource;
        private final Conditions mConditions;
        private final boolean mInOwnOrder;
        private final FolderShuffle mShuffle;

        FilteredVideosLoader(Context context, CursorLoader template, Source source, Conditions conditions,
                             boolean inOwnOrder, FolderShuffle shuffle) {
            super(context, template.getUri(), template.getProjection(), null, null, template.getSortOrder());
            mSource = source;
            mConditions = conditions;
            mInOwnOrder = inOwnOrder;
            mShuffle = shuffle;
        }

        @Override
        public Cursor loadInBackground() {
            String filter = mConditions.toSelection(getContext());
            Videos videos = mSource.find(getContext(), filter);
            setSelection(videos.where + " AND " + filter);
            setSelectionArgs(videos.args);
            return ShuffledCursor.arrange(super.loadInBackground(), mInOwnOrder ? videos.order : null, mShuffle);
        }
    }
}
