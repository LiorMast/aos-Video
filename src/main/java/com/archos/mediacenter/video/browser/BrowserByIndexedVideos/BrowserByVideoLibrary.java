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
import android.os.Bundle;
import android.provider.BaseColumns;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import androidx.core.view.MenuProvider;

import com.archos.mediacenter.video.R;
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
 * and the playback are those of every list of videos (BrowserByVideoSelection), the filter drawer and the
 * shuffle those of BrowserWithTagsFilter.
 *
 * A network location only has videos here once it is in the media library (scanned), as there is no
 * listing of the network folders behind this page.
 */
public class BrowserByVideoLibrary extends BrowserWithTagsFilter {

    private static final String ARG_LIBRARY_ID = "video_library_id";

    private long mLibraryId = -1;
    // null once the library was deleted
    private VideoTagsDb.Library mLibrary;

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
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle state = savedInstanceState != null ? savedInstanceState : getArguments();
        if (state != null) mLibraryId = state.getLong(ARG_LIBRARY_ID, -1);
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong(ARG_LIBRARY_ID, mLibraryId);
    }

    @Override
    public void onResume() {
        // the library may have been renamed or deleted on its edit screen meanwhile
        mLibrary = VideoTagsDb.INSTANCE.getLibrary(requireContext(), mLibraryId);
        super.onResume();
        if (mLibrary == null) getParentFragmentManager().popBackStack();
    }

    @Override
    protected Source getSource() {
        long libraryId = mLibraryId;
        return (context, filter) -> {
            LibraryLocations.Selection locations = LibraryLocations.selection(VideoTagsDb.INSTANCE.getLocations(context, libraryId));
            return new Videos(locations.where, locations.args, null);
        };
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(Menu menu, MenuInflater menuInflater) {
                menu.add(Menu.NONE, R.string.video_library_edit, Menu.NONE, R.string.video_library_edit);
            }

            @Override
            public boolean onMenuItemSelected(MenuItem item) {
                if (item.getItemId() != R.string.video_library_edit) return false;
                editLibrary();
                return true;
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
        return isFiltered() ? R.string.video_library_no_filter_match : R.string.video_library_empty;
    }

    @Override
    public int getEmptyViewButtonLabel() {
        return R.string.video_library_edit;
    }

    @Override
    public boolean showEmptyViewButton() {
        // editing the library doesn't help when the filter keeps none of its videos
        return !isFiltered();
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
}
