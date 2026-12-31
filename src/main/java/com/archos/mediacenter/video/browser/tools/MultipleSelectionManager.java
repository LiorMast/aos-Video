// Copyright 2017 Archos SA
//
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

package com.archos.mediacenter.video.browser.tools;


import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.DataSetObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.AbsListView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.Toast;

import androidx.appcompat.view.ActionMode;
import androidx.core.content.ContextCompat;
import androidx.core.view.MenuItemCompat;
import androidx.preference.PreferenceManager;

import com.archos.filecorelibrary.FileUtils;
import com.archos.filecorelibrary.MetaFile2;
import com.archos.mediacenter.filecoreextension.UriUtils;
import com.archos.mediacenter.utils.trakt.Trakt;
import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.Browser;
import com.archos.mediacenter.video.browser.HeaderGridView;
import com.archos.mediacenter.video.browser.adapters.object.Episode;
import com.archos.mediacenter.video.browser.adapters.object.Movie;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.player.PlayerActivity;
import com.archos.mediacenter.video.utils.CategoryAutoTagger;
import com.archos.mediacenter.video.utils.DbUtils;
import com.archos.mediacenter.video.utils.EditCategoriesDialog;
import com.archos.mediaprovider.video.VideoStore;
import com.archos.mediaprovider.video.VideoStoreImportImpl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The bar of the multiple selection of a list: the number of items ticked, a toggle ticking everything
 * between two taps (RangeSelection), Select all, and what can be done with the ticked items. The range,
 * Select all and Categories only take videos: they pass over folders.
 *
 * Created by alexandre on 21/10/15.
 */
public class MultipleSelectionManager implements ActionMode.Callback {

    // the menu group of what only the page does with them (Browser.addSelectionActions)
    private static final int PAGE_ACTIONS = 1;

    private final Browser mBrowser;
    private final AbsListView mArchosGridView;
    private final SharedPreferences mPreferences;
    private final Context mAppContext;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private ActionMode mActionBar;

    private final RangeSelection mRange = new RangeSelection();
    private final RangeSelection.Items mRangeItems = new RangeSelection.Items() {
        @Override
        public String keyAt(int position) {
            Object item = itemAt(position);
            return item instanceof Video ? ((Video) item).getFilePath() : null;
        }

        @Override
        public boolean isTicked(int position) {
            return mArchosGridView.isItemChecked(position);
        }

        @Override
        public void setTicked(int position, boolean ticked) {
            mArchosGridView.setItemChecked(position, ticked);
        }
    };

    // the items read by position, until the list changes: every tap looks at all the ticked ones
    private final SparseArray<Object> mItems = new SparseArray<>();
    // the adapter they come from; the page may make another one while the selection is on
    private ListAdapter mAdapter;
    private final DataSetObserver mListObserver = new DataSetObserver() {
        @Override
        public void onChanged() {
            onListChanged();
        }

        @Override
        public void onInvalidated() {
            mItems.clear();
        }
    };

    private EditCategoriesDialog mCategoriesDialog;
    // while the videos of the dialog are sorted out in the background, before it opens
    private boolean mOpeningCategories;

    public MultipleSelectionManager(Browser browser, AbsListView listView){
        mBrowser = browser;
        mArchosGridView = listView;
        mAppContext = browser.requireContext().getApplicationContext();
        mPreferences = PreferenceManager.getDefaultSharedPreferences(mAppContext);
    }

    @Override
    public boolean onCreateActionMode(ActionMode mode, Menu menu) {
        mBrowser.addSelectionActions(menu, PAGE_ACTIONS);
        menu.add(0, R.string.select_range, 0, R.string.select_range).setIcon(R.drawable.ic_menu_select_range).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, R.string.select_all, 0, R.string.select_all).setIcon(R.drawable.ic_menu_select_all).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, R.string.video_tags_categories, 0, R.string.video_tags_categories).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0,R.string.copy_on_device_multi, 0,R.string.copy_on_device_multi).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, R.string.video_browser_unindex_file, 0, R.string.video_browser_unindex_file).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, R.string.video_browser_index_file, 0, R.string.video_browser_index_file).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, R.string.mark_as_watched, 0, R.string.mark_as_watched).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.add(0, R.string.mark_as_not_watched, 0, R.string.mark_as_not_watched).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true; // onPrepareActionMode follows
    }

    @Override
    public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
        List<Object> ticked = tickedItems();
        boolean areNotLocal = !ticked.isEmpty();
        boolean areFiles = !ticked.isEmpty();
        boolean areAllIndexed = true;
        boolean hasVideo = false;
        boolean markAsWatched = false;
        boolean markAsUnWatched = false;
        boolean trakt = Trakt.isTraktV2Enabled(mBrowser.getActivity(), mPreferences);

        for (Object obj : ticked) {
            if (obj instanceof Video) {
                Video video = (Video) obj;
                hasVideo = true;
                if (FileUtils.isLocal(video.getFileUri())) areNotLocal = false;
                if (!video.isIndexed()) areAllIndexed = false;
                if (isWatched(video, trakt)) markAsUnWatched = true;
                else markAsWatched = true;
            } else if (obj instanceof MetaFile2) {
                MetaFile2 file = (MetaFile2) obj;
                if (FileUtils.isLocal(file.getUri())) areNotLocal = false;
                if (file.isDirectory()) areFiles = false;
                areAllIndexed = false;
            }
        }

        mode.setTitle(String.valueOf(ticked.size()));
        mode.setSubtitle(mOpeningCategories ? mBrowser.getString(R.string.loading) : !mRange.isOn() ? null
                : mBrowser.getString(mRange.hasStart() ? R.string.select_range_last : R.string.select_range_first));
        MenuItemCompat.setIconTintList(menu.findItem(R.string.select_range), ColorStateList.valueOf(
                ContextCompat.getColor(mAppContext, mRange.isOn() ? R.color.lightblue400 : R.color.white)));
        menu.setGroupVisible(PAGE_ACTIONS, hasVideo);
        menu.findItem(R.string.video_tags_categories).setVisible(hasVideo);
        menu.findItem(R.string.video_browser_unindex_file).setVisible(areAllIndexed && !ticked.isEmpty());
        menu.findItem(R.string.video_browser_index_file).setVisible(!areAllIndexed && areFiles && areNotLocal);
        menu.findItem(R.string.copy_on_device_multi).setVisible(areNotLocal);
        menu.findItem(R.string.mark_as_not_watched).setVisible(areFiles && markAsUnWatched);
        menu.findItem(R.string.mark_as_watched).setVisible(areFiles && markAsWatched);
        return true;
    }

    @Override
    public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
        int actionId = item.getItemId();
        if (actionId == R.string.select_range) {
            mRange.setOn(!mRange.isOn());
            invalidateActionBar();
            return true;
        } else if (actionId == R.string.select_all) {
            selectAll();
            return true;
        } else if (actionId == R.string.video_tags_categories) {
            editCategories();
            return true;
        } else if (actionId == R.string.copy_on_device_multi) {
            mBrowser.startDownloadingVideo(tickedUris());
            return true;
        } else if (actionId == R.string.video_browser_unindex_file) {
            List<Long> toUnindex = new ArrayList<>();
            for (Video video : tickedVideos()) toUnindex.add(video.getId());
            new Thread(() -> DbUtils.markHiddenValue(mAppContext, toUnindex.toArray(new Long[0]), 1)).start();
            mActionBar.finish();
            return true;
        } else if (actionId == R.string.video_browser_index_file) {
            addToLibrary(tickedUris());
            return true;
        } else if (actionId == R.string.mark_as_watched) {
            setWatched(true);
            return true;
        } else if (actionId == R.string.mark_as_not_watched) {
            setWatched(false);
            return true;
        } else if (mBrowser.onSelectionAction(actionId, tickedVideos())) {
            destroyActionBar();
            return true;
        }
        return false;
    }
    @Override
    public void onDestroyActionMode(ActionMode mode) {
        watch(null);
        mBrowser.disableMultiple();
        mActionBar =null;
    }
    public void destroyActionBar(){
        if(mActionBar!=null)
            mActionBar.finish();
    }
    public void setActionBar(ActionMode actionBar) {
        mActionBar = actionBar;
    }

    public void invalidateActionBar() {
        if (mActionBar != null) mActionBar.invalidate();
    }

    /** A tap on an item, whose tick the list has already changed. */
    public void onItemTapped(int position) {
        mRange.onTapped(position, mRangeItems);
        invalidateActionBar();
    }

    /** The page shows again: a category may have been renamed or deleted on its settings meanwhile. */
    public void onPageResumed() {
        if (mCategoriesDialog != null) mCategoriesDialog.refresh();
    }

    public void onPageStopped() {
        if (mCategoriesDialog != null) mCategoriesDialog.dismiss();
    }

    // in the order shown, which is the only one a database cursor is read quickly in
    private void selectAll() {
        for (int position = 0; position < itemCount(); position++) {
            if (itemAt(position) instanceof Video) mArchosGridView.setItemChecked(position, true);
        }
        invalidateActionBar();
    }

    // the list view's own count is late when the list has just changed
    private int itemCount() {
        watch(mArchosGridView.getAdapter());
        return mAdapter == null ? 0 : mAdapter.getCount();
    }

    /** @return the item, or null for a header of the list or a position out of it */
    private Object itemAt(int position) {
        if (position < 0 || position >= itemCount()) return null;
        int index = mItems.indexOfKey(position);
        if (index >= 0) return mItems.valueAt(index);
        Object item = mAdapter.getItem(position);
        mItems.put(position, item);
        return item;
    }

    private void watch(ListAdapter adapter) {
        if (mAdapter == adapter) return;
        if (mAdapter != null) mAdapter.unregisterDataSetObserver(mListObserver);
        mAdapter = adapter;
        mItems.clear();
        if (mAdapter != null) mAdapter.registerDataSetObserver(mListObserver);
    }

    /**
     * Reads the ticked items again. A list whose items have ids moves the ticks along with them by itself;
     * in another one (a folder) a tick would now be on another file: it goes.
     */
    private void onListChanged() {
        SparseArray<Object> before = mItems.clone();
        mItems.clear();
        for (int position : tickedPositions()) {
            Object item = itemAt(position);
            if (mAdapter.hasStableIds()) mAdapter.getItemId(position); // read in this order, see selectAll
            else if (!isSame(before.get(position), item)) mArchosGridView.setItemChecked(position, false);
        }
        // once the list and its page are done with the change
        mMain.post(this::invalidateActionBar);
    }

    private static boolean isSame(Object before, Object now) {
        if (before instanceof Video && now instanceof Video)
            return ((Video) before).getFilePath().equals(((Video) now).getFilePath());
        if (before instanceof MetaFile2 && now instanceof MetaFile2)
            return ((MetaFile2) before).getUri().equals(((MetaFile2) now).getUri());
        return false;
    }

    private List<Integer> tickedPositions() {
        List<Integer> positions = new ArrayList<>();
        SparseBooleanArray ticked = mArchosGridView.getCheckedItemPositions();
        if (ticked == null) return positions;
        for (int i = 0; i < ticked.size(); i++) {
            if (ticked.valueAt(i)) positions.add(ticked.keyAt(i));
        }
        return positions;
    }

    private List<Object> tickedItems() {
        List<Object> items = new ArrayList<>();
        for (int position : tickedPositions()) {
            Object item = itemAt(position);
            if (item != null) items.add(item);
        }
        return items;
    }

    private List<Video> tickedVideos() {
        List<Video> videos = new ArrayList<>();
        for (Object item : tickedItems()) {
            if (item instanceof Video) videos.add((Video) item);
        }
        return videos;
    }

    private List<Uri> tickedUris() {
        int firstPosition = 0;
        if(mArchosGridView instanceof HeaderGridView){
            firstPosition += ((HeaderGridView) mArchosGridView).getOffset();
        }
        else if(mArchosGridView instanceof ListView){
            firstPosition += ((ListView) mArchosGridView).getHeaderViewsCount()   ;
        }
        List<Uri> uris = new ArrayList<>();
        for (int position : tickedPositions()) uris.add(mBrowser.getRealPathUriFromPosition(position - firstPosition));
        return uris;
    }

    // with Trakt, movies and episodes have a flag of their own for it
    private static boolean isWatched(Video video, boolean trakt) {
        return trakt && (video instanceof Movie || video instanceof Episode) ? video.isWatched()
                : video.getResumeMs() == PlayerActivity.LAST_POSITION_END;
    }

    private void setWatched(boolean watched) {
        boolean trakt = Trakt.isTraktV2Enabled(mAppContext, mPreferences);
        List<Video> videos = new ArrayList<>();
        for (Video video : tickedVideos()) {
            if (video.isIndexed() && isWatched(video, trakt) != watched) videos.add(video);
        }
        if (videos.isEmpty()) return;
        new Thread(() -> DbUtils.setWatched(mAppContext, videos, watched)).start();
        if (trakt) Toast.makeText(mAppContext, R.string.trakt_toast_syncing, Toast.LENGTH_SHORT).show();
    }

    private void addToLibrary(List<Uri> uris) {
        new Thread(() -> {
            for (Uri uri : uris) VideoStore.requestIndexing(uri, mAppContext);
        }).start();
    }

    /** Sorts out the ticked videos in the background, then opens the categories dialog on the ones that can have some. */
    private void editCategories() {
        if (mOpeningCategories || mCategoriesDialog != null) return;
        mOpeningCategories = true; // takes seconds with thousands of videos: the bar says so
        mActionBar.invalidate();
        List<Video> videos = tickedVideos();
        new Thread(() -> {
            List<String> paths = new ArrayList<>();
            List<Uri> toAdd = new ArrayList<>();
            List<String> inLibrary = new ArrayList<>();
            Map<Uri, Boolean> noMediaFolders = new HashMap<>();
            for (Video video : videos) {
                if (video.isIndexed()) inLibrary.add(video.getFilePath());
                else if (canBeAdded(video.getFileUri(), noMediaFolders)) toAdd.add(video.getFileUri());
                else continue;
                paths.add(video.getFilePath());
            }
            // a category whose name is in a file name comes with it, as on the details page
            CategoryAutoTagger.syncPaths(mAppContext, inLibrary);
            mMain.post(() -> {
                mOpeningCategories = false;
                if (mActionBar == null) return;
                mActionBar.invalidate();
                if (mBrowser.isResumed()) showCategories(paths, toAdd, videos.size() - paths.size());
            });
        }).start();
    }

    // like the details page, which adds the videos it shows; the files of a folder share the answer of their folder
    private static boolean canBeAdded(Uri uri, Map<Uri, Boolean> noMediaFolders) {
        String name = FileUtils.getName(uri);
        if (!UriUtils.isIndexable(uri) || name == null || name.endsWith("torrent")) return false;
        Uri folder = FileUtils.getParentUrl(uri);
        Boolean noMedia = noMediaFolders.get(folder);
        if (noMedia == null) {
            noMedia = VideoStoreImportImpl.isNoMediaPath(uri);
            noMediaFolders.put(folder, noMedia);
        }
        return !noMedia;
    }

    /**
     * @param toAdd the videos to add to the library once they are given a category
     * @param leftOut how many of the ticked videos can't be in the library
     */
    private void showCategories(List<String> paths, List<Uri> toAdd, int leftOut) {
        if (paths.isEmpty()) {
            Toast.makeText(mAppContext, R.string.video_tags_none_taggable, Toast.LENGTH_LONG).show();
            return;
        }
        List<String> message = new ArrayList<>();
        if (!toAdd.isEmpty()) message.add(quantity(R.plurals.video_tags_adds_to_library, toAdd.size()));
        if (leftOut > 0) message.add(quantity(R.plurals.video_tags_left_out, leftOut));
        mCategoriesDialog = new EditCategoriesDialog(mBrowser.requireActivity(), paths,
                quantity(R.plurals.video_tags_categories_of, paths.size()),
                message.isEmpty() ? null : TextUtils.join(" ", message), new EditCategoriesDialog.Listener() {
            private boolean mChanged;

            @Override
            public void onCategoriesChanged() {
                if (!mChanged) addToLibrary(toAdd);
                mChanged = true;
            }

            @Override
            public void onClosed() {
                mCategoriesDialog = null;
                // the page may have listed its files again under the dialog, which clears the ticks
                if (mChanged || mArchosGridView.getCheckedItemCount() == 0) destroyActionBar();
                if (mChanged && mBrowser.isResumed()) mBrowser.onVideoTagsChanged(); // else once it is resumed
            }
        });
        mCategoriesDialog.show();
    }

    private String quantity(int plural, int count) {
        return mBrowser.getResources().getQuantityString(plural, count, count);
    }
}
