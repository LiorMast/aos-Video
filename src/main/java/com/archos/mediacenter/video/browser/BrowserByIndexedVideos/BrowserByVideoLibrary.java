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
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.BaseColumns;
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
import com.archos.mediacenter.video.utils.LibraryLocations;
import com.archos.mediacenter.video.utils.VideoLibraryActivity;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediacenter.video.utils.VideoTagsFilter;
import com.archos.mediaprovider.video.LoaderUtils;
import com.archos.mediaprovider.video.VideoStore;

import java.util.List;

/**
 * The videos of a library (VideoTagsDb): the videos of the media library whose path is in any of its
 * locations, shown as one list. The sort menu, the filter hiding the watched videos, the view modes
 * and the playback are those of every list of videos (BrowserByVideoSelection).
 *
 * A network location only has videos here once it is in the media library (scanned), as there is no
 * listing of the network folders behind this page.
 *
 * Its filter drawer (VideoTagsFilterDrawer, at its right) narrows the videos to the liked ones, the ones
 * in every one of some categories, or the ones in no category.
 */
public class BrowserByVideoLibrary extends BrowserByVideoSelection {

    private static final String ARG_LIBRARY_ID = "video_library_id";

    private long mLibraryId = -1;
    // null once the library was deleted
    private VideoTagsDb.Library mLibrary;
    private VideoTagsFilter mFilter = new VideoTagsFilter();
    private VideoTagsFilterDrawer mFilterDrawer;

    /** @return the page showing the videos of that library */
    public static BrowserByVideoLibrary forLibrary(long libraryId) {
        BrowserByVideoLibrary fragment = new BrowserByVideoLibrary();
        Bundle args = new Bundle();
        args.putLong(ARG_LIBRARY_ID, libraryId);
        fragment.setArguments(args);
        return fragment;
    }

    /** @return the page showing the videos of that library that are in that category */
    public static BrowserByVideoLibrary forLibrary(long libraryId, long categoryId) {
        BrowserByVideoLibrary fragment = forLibrary(libraryId);
        VideoTagsFilter.forCategory(categoryId).toBundle(fragment.getArguments());
        return fragment;
    }

    /**
     * @param path a video's path, as the media library writes it
     * @return the first library (by name) with a location the video is in, or null if none has it
     */
    public static VideoTagsDb.Library libraryContaining(Context context, String path) {
        for (VideoTagsDb.Library library : VideoTagsDb.INSTANCE.getLibraries(context)) {
            for (String location : VideoTagsDb.INSTANCE.getLocations(context, library.id))
                if (LibraryLocations.contains(location, path)) return library;
        }
        return null;
    }

    @Override
    protected boolean supportsShuffle() {
        return true;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle state = savedInstanceState != null ? savedInstanceState : getArguments();
        if (state != null) mLibraryId = state.getLong(ARG_LIBRARY_ID, -1);
        mFilter = VideoTagsFilter.fromBundle(state);
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong(ARG_LIBRARY_ID, mLibraryId);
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
    public void onResume() {
        // the library may have been renamed or deleted on its edit screen meanwhile
        mLibrary = VideoTagsDb.INSTANCE.getLibrary(requireContext(), mLibraryId);
        // categories may have been deleted on the Category settings screen meanwhile
        if (mFilterDrawer != null) mFilterDrawer.refresh();
        else mFilter.retainExisting(requireContext());
        super.onResume(); // restarts the loader and sets the title
        if (mLibrary == null) getParentFragmentManager().popBackStack();
        else VideoTagsFilterDrawer.showSummary(this, mFilter.summary(requireContext()));
    }

    @Override
    public void onPause() {
        // the next page has no filter
        VideoTagsFilterDrawer.showSummary(this, null);
        super.onPause();
    }

    private void onFilterChanged() {
        if (!isAdded()) return;
        LoaderManager.getInstance(this).restartLoader(0, null, this);
        VideoTagsFilterDrawer.showSummary(this, mFilter.summary(requireContext()));
    }

    @Override
    protected boolean selectsOnLongPress() {
        return true;
    }

    @Override
    public void onVideoTagsChanged() {
        if (mFilter.isActive()) onFilterChanged();
    }

    @Override
    public Loader<Cursor> onCreateLoader(int id, Bundle args) {
        // same columns, grouping and sort as the other pages showing a set of videos
        CursorLoader template = (CursorLoader) new VideosSelectionLoader(getContext(), "-1", mSortOrder).getV4CursorLoader(true, false);
        return new LibraryVideosLoader(requireContext(), template.getUri(), template.getProjection(),
                template.getSortOrder(), mLibraryId, mHideWatched, new VideoTagsFilter(mFilter), shuffleSnapshot());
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
                menu.add(Menu.NONE, R.string.video_library_edit, Menu.NONE, R.string.video_library_edit);
            }

            @Override
            public boolean onMenuItemSelected(MenuItem item) {
                if (item.getItemId() == R.string.video_tags_filter) {
                    if (mFilterDrawer != null) mFilterDrawer.open();
                    return true;
                } else if (item.getItemId() == R.string.video_library_edit) {
                    editLibrary();
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner());
    }

    private void editLibrary() {
        startActivity(new Intent(requireContext(), VideoLibraryActivity.class)
                .putExtra(VideoLibraryActivity.EXTRA_LIBRARY_ID, mLibraryId));
    }

    @Override
    protected String getActionBarTitle() {
        return mLibrary != null ? mLibrary.name : "";
    }

    @Override
    public int getEmptyMessage() {
        return mFilter.isActive() ? R.string.video_library_no_filter_match : R.string.video_library_empty;
    }

    @Override
    public int getEmptyViewButtonLabel() {
        return R.string.video_library_edit;
    }

    @Override
    public boolean showEmptyViewButton() {
        // editing the library doesn't help when the filter keeps none of its videos
        return !mFilter.isActive();
    }

    @Override
    protected boolean onEmptyviewButtonClick() {
        editLibrary();
        return true;
    }

    /**
     * @param locations the locations of a library, as VideoTagsDb returns them
     * @return how many videos of the media library are in them, not counting the ones the user hid.
     * Not on the main thread.
     */
    public static int countVideos(Context context, List<String> locations) {
        LibraryLocations.Selection selection = LibraryLocations.selection(locations);
        String where = selection.where + " AND " + LoaderUtils.HIDE_USER_HIDDEN_FILTER;
        try (Cursor c = context.getContentResolver().query(VideoStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{BaseColumns._ID}, where, selection.args, null)) {
            return c == null ? 0 : c.getCount();
        }
    }

    /**
     * Reads the locations of the library in the background, then queries the media library like
     * VideosSelectionLoader: with the sort and the columns of the template, and the selection of its own.
     */
    private static final class LibraryVideosLoader extends CursorLoader {
        private final long mLibraryId;
        private final boolean mHideWatched;
        private final VideoTagsFilter mFilter;
        private final FolderShuffle mShuffle;

        LibraryVideosLoader(Context context, Uri uri, String[] projection, String sortOrder,
                            long libraryId, boolean hideWatched, VideoTagsFilter filter, FolderShuffle shuffle) {
            super(context, uri, projection, null, null, sortOrder);
            mLibraryId = libraryId;
            mHideWatched = hideWatched;
            mFilter = filter;
            mShuffle = shuffle;
        }

        @Override
        public Cursor loadInBackground() {
            LibraryLocations.Selection locations = LibraryLocations.selection(
                    VideoTagsDb.INSTANCE.getLocations(getContext(), mLibraryId));
            StringBuilder selection = new StringBuilder(locations.where);
            if (LoaderUtils.mustHideUserHiddenObjects())
                selection.append(" AND ").append(LoaderUtils.HIDE_USER_HIDDEN_FILTER);
            // the selection replaces the template's, which is where the filter would have been applied
            if (mHideWatched)
                selection.append(" AND ").append(LoaderUtils.HIDE_WATCHED_FILTER);
            if (mFilter.isActive()) {
                // videos added to the library since may have a category name in their file name
                if (mFilter.usesCategories()) CategoryAutoTagger.syncLibrary(getContext());
                selection.append(" AND ").append(mFilter.librarySelection(getContext()));
            }
            setSelection(selection.toString());
            setSelectionArgs(locations.args);
            return ShuffledCursor.arrange(super.loadInBackground(), mShuffle);
        }
    }
}
