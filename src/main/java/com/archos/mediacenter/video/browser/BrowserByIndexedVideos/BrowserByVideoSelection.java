// Copyright 2026 Courville Software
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

package com.archos.mediacenter.video.browser.BrowserByIndexedVideos;

import android.database.Cursor;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import androidx.appcompat.app.AlertDialog;

import androidx.core.view.MenuItemCompat;
import androidx.core.view.MenuProvider;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.Loader;

import com.archos.mediacenter.utils.ActionBarSubmenu;
import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.Browser;
import com.archos.mediacenter.video.browser.filebrowsing.FolderShuffle;
import com.archos.mediacenter.video.browser.loader.VideosSelectionLoader;
import com.archos.mediacenter.video.utils.SortOrder;
import com.archos.mediacenter.video.utils.VideoPreferencesCommon;
import com.archos.mediacenter.video.utils.VideoUtils;
import com.archos.mediaprovider.video.VideoStore;
import com.archos.mediaprovider.video.VideoStore.MediaColumns;
import com.archos.mediaprovider.video.VideoStore.Video.VideoColumns;

import java.util.concurrent.ThreadLocalRandom;

public class BrowserByVideoSelection extends CursorBrowserByVideo {

    private static final boolean DBG = false;
    private static final String TAG = "BrowserByVideoSelection";

	public static final String SELECTION_ALL_MOVIES = VideoStore.Video.VideoColumns.SCRAPER_MOVIE_ID + " IS NOT NULL";

	public static final String DEFAULT_SORT = "name COLLATE LOCALIZED";

	static final String SORT_PARAM_KEY = BrowserByVideoSelection.class.getName()+"_SORT";

	// To be put in args to select only a subset of the movies
	static final public String LIST_OF_IDS = "ListOfMovieIds";

	private static final String SHUFFLE_STATE = "shuffleState";

	// the order a page has by itself (getOwnOrderLabel), in place of a sort order of the database
	private static final String OWN_ORDER = "own_order";
	private static final int MENU_ITEM_OWN_ORDER = 0xA0;

	protected String mSortOrder = DEFAULT_SORT;
	private FolderShuffle mShuffle = new FolderShuffle();
	private AlertDialog mShuffleHistoryDialog;

	/** @return true for the pages offering to show their videos in a random order */
	protected boolean supportsShuffle() {
		return false;
	}

	/**
	 * @return the name of the order the videos of the page come in by themselves, e.g. the best first, or 0
	 * for a page without one. It is the first of the sort menu, and the one the page opens with: the sort
	 * chosen on the other pages is neither used nor changed.
	 */
	protected int getOwnOrderLabel() {
		return 0;
	}

	protected final boolean isInOwnOrder() {
		return OWN_ORDER.equals(mSortOrder);
	}

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		if (savedInstanceState!=null) {
			mSortOrder = savedInstanceState.getString(SORT_PARAM_KEY);
			mShuffle = FolderShuffle.fromLongArray(savedInstanceState.getLongArray(SHUFFLE_STATE));
		}
        else if (getArguments()!=null && getArguments().getString(SORT_PARAM_KEY, null)!=null){
            mSortOrder = getArguments().getString(SORT_PARAM_KEY, null);
        }
		else if (getOwnOrderLabel() != 0) {
			mSortOrder = OWN_ORDER;
		}
		else {
			mSortOrder = mPreferences.getString(SORT_PARAM_KEY, DEFAULT_SORT);
		}

		mTitle = null; // no default title because there may be the NAVIGATION_MODE_LIST list at this place instead
		Bundle args = getArguments();
		if (args != null) {
		    mTitle = args.getString(CursorBrowserByVideo.SUBCATEGORY_NAME);
		}
		mHideOption = true;
        mHideWatched = mPreferences.getBoolean(VideoPreferencesCommon.KEY_HIDE_WATCHED,false);
	}

	@Override
	public void onDestroy() {
		// Save the sort mode
		if (getOwnOrderLabel() == 0) mPreferences.edit()
		.putString(SORT_PARAM_KEY, mSortOrder)
		.apply();

		super.onDestroy();
	}

	@Override
	public void onSaveInstanceState(Bundle state) {
		super.onSaveInstanceState(state);
		state.putString(SORT_PARAM_KEY, mSortOrder);
		state.putLongArray(SHUFFLE_STATE, mShuffle.toLongArray());
	}

	@Override
	public void onStop() {
		if (mShuffleHistoryDialog != null) {
			mShuffleHistoryDialog.dismiss();
			mShuffleHistoryDialog = null;
		}
		super.onStop();
	}

	/** @return a copy of the shuffle for the loader, which orders the videos in the background (ShuffledCursor) */
	protected FolderShuffle shuffleSnapshot() {
		return FolderShuffle.fromLongArray(mShuffle.toLongArray());
	}

	@Override
	public void onLoadFinished(Loader<Cursor> loader, Cursor cursor) {
		if (loader.getId() == 0 && cursor instanceof ShuffledCursor)
			mShuffle.setKeys(((ShuffledCursor) cursor).getKeys());
		super.onLoadFinished(loader, cursor);
	}

	private void shuffle() {
		mShuffle.shuffle(ThreadLocalRandom.current(), System.currentTimeMillis());
		applyShuffleOrder();
	}

	private void showShuffleHistory() {
		mShuffleHistoryDialog = ShuffleMenuButton.showHistory(requireContext(), mShuffle,
				this::applyShuffleOrder, () -> mShuffleHistoryDialog = null);
	}

	/** Shows the videos in the order mShuffle now gives, from the top of the list */
	private void applyShuffleOrder() {
		LoaderManager.getInstance(this).restartLoader(0, null, this);
		if (mArchosGridView != null) mArchosGridView.setSelection(0);
		requireActivity().invalidateOptionsMenu();
	}

	@Override
	public int getDefaultViewMode() {
		return VideoUtils.VIEW_MODE_GRID;
	}

	@Override
	public int getEmptyMessage() {
		return R.string.scraper_no_movie_text;
	}

	@Override
	public int getEmptyViewButtonLabel() {
		return R.string.scraper_no_movie_button_label;
	}

	public boolean showEmptyViewButton() {
		return true;
	}

	@Override
	protected String getActionBarTitle() {
	    return mTitle;
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		requireActivity().addMenuProvider(new MenuProvider() {
			@Override
			public void onCreateMenu(Menu menu, MenuInflater menuInflater) {
				menu.removeItem(Browser.MENU_VIEW_MODE);
				if (mBrowserAdapter != null && !mBrowserAdapter.isEmpty() && mSortModeSubmenu != null) {
					MenuItem sortMenuItem = menu.add(Browser.MENU_VIEW_MODE_GROUP, Browser.MENU_VIEW_MODE, Menu.NONE, R.string.sort_mode);
					sortMenuItem.setIcon(R.drawable.ic_menu_sort);
					sortMenuItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
					mSortModeSubmenu.attachMenuItem(sortMenuItem);
					mSortModeSubmenu.clear();
					if (getOwnOrderLabel() != 0)
						mSortModeSubmenu.addSubmenuItem(0, getOwnOrderLabel(), MENU_ITEM_SORT+MENU_ITEM_OWN_ORDER);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_name_asc,       MENU_ITEM_SORT+MENU_ITEM_NAME    +MENU_ITEM_ASC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_name_desc,      MENU_ITEM_SORT+MENU_ITEM_NAME    +MENU_ITEM_DESC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_year_asc,       MENU_ITEM_SORT+MENU_ITEM_YEAR    +MENU_ITEM_ASC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_year_desc,      MENU_ITEM_SORT+MENU_ITEM_YEAR    +MENU_ITEM_DESC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_duration_asc,   MENU_ITEM_SORT+MENU_ITEM_DURATION+MENU_ITEM_ASC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_duration_desc,  MENU_ITEM_SORT+MENU_ITEM_DURATION+MENU_ITEM_DESC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_rating_asc,     MENU_ITEM_SORT+MENU_ITEM_RATING  +MENU_ITEM_DESC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_date_added_desc, MENU_ITEM_SORT+MENU_ITEM_ADDED+MENU_ITEM_DESC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_date_added_asc,  MENU_ITEM_SORT+MENU_ITEM_ADDED+MENU_ITEM_ASC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_watch_count_desc, MENU_ITEM_SORT+MENU_ITEM_WATCH_COUNT+MENU_ITEM_DESC);
					mSortModeSubmenu.addSubmenuItem(0, R.string.sort_by_watch_count_asc,  MENU_ITEM_SORT+MENU_ITEM_WATCH_COUNT+MENU_ITEM_ASC);
					int initId = sortorder2itemid(mSortOrder);
					if (initId == -1) {
						mSortModeSubmenu.selectSubmenuItem(0);
					} else {
						int position = mSortModeSubmenu.getPosition(initId);
						mSortModeSubmenu.selectSubmenuItem(position < 0 ? 0 : position);
					}
				}
			}
			@Override
			public void onPrepareMenu(Menu menu) {
				MenuItem item = menu.findItem(Browser.MENU_VIEW_MODE);
				if (item != null) item.setIcon(R.drawable.ic_menu_sort);
				if (!supportsShuffle()) return;
				MenuItem shuffle = menu.findItem(R.string.shuffle_videos);
				if (shuffle == null) {
					// always an icon, whatever the other actions of the page; a long press opens the history
					shuffle = menu.add(Menu.NONE, R.string.shuffle_videos, Menu.NONE, R.string.shuffle_videos)
							.setIcon(R.drawable.ic_menu_shuffle);
					shuffle.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
					ShuffleMenuButton.install(requireContext(), shuffle, BrowserByVideoSelection.this::shuffle,
							BrowserByVideoSelection.this::showShuffleHistory);
					menu.add(Menu.NONE, R.string.shuffle_history, Menu.NONE, R.string.shuffle_history);
				}
				boolean canShuffle = mBrowserAdapter != null && mBrowserAdapter.getCount() >= 2;
				shuffle.setVisible(canShuffle);
				MenuItem history = menu.findItem(R.string.shuffle_history);
				if (history != null) history.setVisible(canShuffle && mShuffle.hasHistory());
			}
			@Override
			public boolean onMenuItemSelected(MenuItem item) {
				if (!supportsShuffle()) return false;
				if (item.getItemId() == R.string.shuffle_videos) {
					shuffle();
					return true;
				} else if (item.getItemId() == R.string.shuffle_history) {
					showShuffleHistory();
					return true;
				}
				return false;
			}
		}, getViewLifecycleOwner());
	}
	@Override
	public void onSubmenuItemSelected(ActionBarSubmenu submenu, int position, long itemId) {
		if (submenu==mSortModeSubmenu) {
			if ((itemId & MENU_ITEM_SORT_MASK)==MENU_ITEM_SORT) {
				mSortOrder = itemid2sortorder((int)itemId);
				mShuffle.showSorted(); // the shuffle stays in the history
				// It's not enough to call notifyDataSetChanged() here to have the sort mode changed, must reset at Loader level. 
				LoaderManager.getInstance(this).restartLoader(0, null, this);
			}
		}
		else {
			super.onSubmenuItemSelected(submenu, position, itemId);
		}
	}

	private static String itemid2sortorder(int itemid) {
		if ((itemid & MENU_ITEM_SORT_TYPE_MASK) == MENU_ITEM_OWN_ORDER) return OWN_ORDER;

		String sortOrder = DEFAULT_SORT;
        boolean parseOrderAfterType = true;
        boolean isDesc = (itemid & MENU_ITEM_SORT_ORDER_MASK) == MENU_ITEM_DESC;

		switch (itemid & MENU_ITEM_SORT_TYPE_MASK) {
		// What is sorted
		case MENU_ITEM_NAME:
			sortOrder = "name COLLATE LOCALIZED";
			break;
		case MENU_ITEM_YEAR:
			sortOrder = VideoColumns.SCRAPER_M_YEAR + (isDesc ? " DESC, " : " ASC, ") + VideoColumns.SCRAPER_M_RELEASE_DATE + (isDesc ? " DESC" : " ASC");
			parseOrderAfterType = false;
			break;
		case MENU_ITEM_DURATION:
		    sortOrder = SortOrder.DURATION.get(isDesc);
		    parseOrderAfterType = false;
			break;
		case MENU_ITEM_RATING:
		    sortOrder = SortOrder.SCRAPER_M_RATING.get(isDesc);
		    parseOrderAfterType = false;
			break;
		case MENU_ITEM_ADDED:
			sortOrder = MediaColumns.DATE_ADDED;
			break;
		case MENU_ITEM_WATCH_COUNT:
		    // the videos with the same count by name
		    sortOrder = SortOrder.WATCH_COUNT.get(isDesc) + ", name COLLATE LOCALIZED";
		    parseOrderAfterType = false;
			break;
		}

		if (parseOrderAfterType) {
		    // Order of the sort
		    switch (itemid & MENU_ITEM_SORT_ORDER_MASK) {
		        case MENU_ITEM_ASC:
		            sortOrder += " ASC";
		            break;
		        case MENU_ITEM_DESC:
		            sortOrder += " DESC";
		            break;
		    }
		}

		if (DBG) Log.d(TAG, "itemid2sortorder: sortOrder="+sortOrder);
		return sortOrder;
	}

	/**
	 * Returns -1 if given sortOrder can't be found in the menuid list
	 * @param sortOrder
	 * @return
	 */
	private static int sortorder2itemid(String sortOrder) {
		int itemId = MENU_ITEM_SORT;
		if (OWN_ORDER.equals(sortOrder)) return itemId | MENU_ITEM_OWN_ORDER;

		// first: the sort by watch count ends with a sort by name
		if (sortOrder.contains(VideoColumns.ARCHOS_WATCH_COUNT)) {
			itemId |= MENU_ITEM_WATCH_COUNT;
		}
		else if (sortOrder.contains("name")) {
			itemId |= MENU_ITEM_NAME;
		}
		else if (sortOrder.contains(VideoColumns.SCRAPER_M_YEAR)) {
			itemId |= MENU_ITEM_YEAR;
		}
		else if (sortOrder.contains(VideoColumns.DURATION)) {
			itemId |= MENU_ITEM_DURATION;
		}
		else if (sortOrder.contains(VideoColumns.SCRAPER_M_RATING)) {
			itemId |= MENU_ITEM_RATING;
		}
		else if (sortOrder.contains(MediaColumns.DATE_ADDED)) {
			itemId |= MENU_ITEM_ADDED;
		}
		else {
			return -1; // better return an error in case we don't manage to find what is the current settings (it may be not supported anymore)
		}

		if (sortOrder.contains("ASC")) {
			itemId |= MENU_ITEM_ASC;
		} else if (sortOrder.contains("DESC")) {
			itemId |= MENU_ITEM_DESC;
		} else {
			return -1; // better return an error in case we don't manage to find what is the current settings (it may be not supported anymore)
		}

		return itemId;

	}

	@Override
	public Loader<Cursor> onCreateLoader(int id, Bundle args2) {
		if(getArguments()!=null){
			String listOfMoviesIds = getArguments().getString(BrowserByVideoSelection.LIST_OF_IDS);
			if (listOfMoviesIds != null)
				return new VideosSelectionLoader(getContext(), listOfMoviesIds, mSortOrder).getV4CursorLoader(true, mPreferences.getBoolean(VideoPreferencesCommon.KEY_HIDE_WATCHED, false));
		}
		return null;
	}
}
