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
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.MenuProvider;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.CursorLoader;
import androidx.loader.content.Loader;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.loader.VideosSelectionLoader;
import com.archos.mediacenter.video.utils.CategoryAutoTagger;
import com.archos.mediacenter.video.utils.VideoCategoriesActivity;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediaprovider.video.LoaderUtils;
import com.archos.mediaprovider.video.VideoStore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * The library videos that are liked or in a category (VideoTagsDb), optionally narrowed to the liked
 * ones and to the videos in any of the chosen categories.
 */
public class BrowserByVideoTags extends BrowserByVideoSelection {

    private static final String ARG_CATEGORY_IDS = "video_category_ids";
    private static final String STATE_LIKED_ONLY = "video_tags_liked_only";

    // SQLite of old Android releases accepts 999 arguments at most
    private static final int PATHS_PER_QUERY = 500;

    private boolean mLikedOnly;
    private final ArrayList<Long> mCategoryIds = new ArrayList<>();
    private AlertDialog mFilterDialog;

    /** @return the page showing the videos in that category */
    public static BrowserByVideoTags forCategory(long categoryId) {
        BrowserByVideoTags fragment = new BrowserByVideoTags();
        Bundle args = new Bundle();
        args.putLongArray(ARG_CATEGORY_IDS, new long[]{categoryId});
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle state = savedInstanceState != null ? savedInstanceState : getArguments();
        if (state != null) {
            mLikedOnly = state.getBoolean(STATE_LIKED_ONLY, false);
            long[] ids = state.getLongArray(ARG_CATEGORY_IDS);
            if (ids != null) for (long id : ids) mCategoryIds.add(id);
        }
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(STATE_LIKED_ONLY, mLikedOnly);
        state.putLongArray(ARG_CATEGORY_IDS, toArray(mCategoryIds));
    }

    @Override
    public void onResume() {
        // a category disappears with its last video, which may have been edited meanwhile
        List<Long> existing = new ArrayList<>();
        for (VideoTagsDb.Category category : VideoTagsDb.INSTANCE.getAllCategories(requireContext())) existing.add(category.id);
        mCategoryIds.retainAll(existing);
        super.onResume(); // restarts the loader
    }

    @Override
    public void onStop() {
        if (mFilterDialog != null) {
            mFilterDialog.dismiss();
            mFilterDialog = null;
        }
        super.onStop();
    }

    @Override
    public Loader<Cursor> onCreateLoader(int id, Bundle args) {
        // same columns, grouping and sort as the other pages showing a set of videos
        CursorLoader template = (CursorLoader) new VideosSelectionLoader(getContext(), "-1", mSortOrder).getV4CursorLoader(true, false);
        return new TaggedVideosLoader(requireContext(), template.getUri(), template.getProjection(), template.getSortOrder(),
                mLikedOnly, new ArrayList<>(mCategoryIds));
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(Menu menu, MenuInflater menuInflater) {
                menu.add(Menu.NONE, R.string.video_tags_liked_only, Menu.NONE, R.string.video_tags_liked_only)
                        .setIcon(mLikedOnly ? R.drawable.ic_menu_favorite : R.drawable.ic_menu_favorite_border)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                menu.add(Menu.NONE, R.string.video_tags_filter, Menu.NONE, R.string.video_tags_filter)
                        .setIcon(R.drawable.ic_menu_filter)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                menu.add(Menu.NONE, R.string.video_tags_settings, Menu.NONE, R.string.video_tags_settings);
            }

            @Override
            public boolean onMenuItemSelected(MenuItem item) {
                if (item.getItemId() == R.string.video_tags_liked_only) {
                    mLikedOnly = !mLikedOnly;
                    applyFilter();
                    return true;
                } else if (item.getItemId() == R.string.video_tags_filter) {
                    showFilter();
                    return true;
                } else if (item.getItemId() == R.string.video_tags_settings) {
                    // a deleted category leaves the filter in onResume
                    startActivity(new Intent(requireContext(), VideoCategoriesActivity.class));
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner());
    }

    private void showFilter() {
        final List<VideoTagsDb.Category> all = VideoTagsDb.INSTANCE.getAllCategories(requireContext());
        if (all.isEmpty()) {
            Toast.makeText(requireContext(), R.string.video_tags_empty, Toast.LENGTH_LONG).show();
            return;
        }
        CharSequence[] names = new CharSequence[all.size()];
        final boolean[] checked = new boolean[all.size()];
        for (int i = 0; i < all.size(); i++) {
            names[i] = all.get(i).name;
            checked[i] = mCategoryIds.contains(all.get(i).id);
        }
        mFilterDialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.video_tags_filter)
                .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    mCategoryIds.clear();
                    for (int i = 0; i < all.size(); i++) if (checked[i]) mCategoryIds.add(all.get(i).id);
                    applyFilter();
                })
                .setNeutralButton(R.string.video_tags_clear, (dialog, which) -> {
                    mCategoryIds.clear();
                    applyFilter();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(dialog -> { if (mFilterDialog == dialog) mFilterDialog = null; })
                .show();
    }

    private void applyFilter() {
        LoaderManager.getInstance(this).restartLoader(0, null, this);
        if (getActivity() != null && ((AppCompatActivity) getActivity()).getSupportActionBar() != null)
            ((AppCompatActivity) getActivity()).getSupportActionBar().setTitle(getActionBarTitle());
        requireActivity().invalidateOptionsMenu();
    }

    @Override
    protected String getActionBarTitle() {
        List<String> names = new ArrayList<>();
        if (!mCategoryIds.isEmpty()) {
            for (VideoTagsDb.Category category : VideoTagsDb.INSTANCE.getAllCategories(requireContext()))
                if (mCategoryIds.contains(category.id)) names.add(category.name);
        }
        if (!names.isEmpty()) return TextUtils.join(", ", names);
        return getString(mLikedOnly ? R.string.video_tags_liked_title : R.string.video_tags_page_title);
    }

    @Override
    public int getEmptyMessage() {
        return R.string.video_tags_empty;
    }

    @Override
    public boolean showEmptyViewButton() {
        return false;
    }

    private static long[] toArray(List<Long> ids) {
        long[] array = new long[ids.size()];
        for (int i = 0; i < array.length; i++) array[i] = ids.get(i);
        return array;
    }

    /**
     * @return the library ids of the videos at these paths, comma separated, or -1 if none is in the
     * library (an id list keeps the final query short, whatever the number of videos)
     */
    static String libraryIds(Context context, Collection<String> paths) {
        List<String> remaining = new ArrayList<>(paths);
        StringBuilder ids = new StringBuilder();
        for (int start = 0; start < remaining.size(); start += PATHS_PER_QUERY) {
            List<String> chunk = remaining.subList(start, Math.min(remaining.size(), start + PATHS_PER_QUERY));
            StringBuilder where = new StringBuilder(VideoStore.MediaColumns.DATA).append(" IN (");
            for (int i = 0; i < chunk.size(); i++) where.append(i == 0 ? "?" : ",?");
            where.append(')');
            try (Cursor c = context.getContentResolver().query(VideoStore.Video.Media.EXTERNAL_CONTENT_URI,
                    new String[]{BaseColumns._ID}, where.toString(), chunk.toArray(new String[0]), null)) {
                while (c != null && c.moveToNext()) {
                    if (ids.length() > 0) ids.append(',');
                    ids.append(c.getLong(0));
                }
            }
        }
        return ids.length() == 0 ? "-1" : ids.toString();
    }

    /** Resolves the tags to library ids in the background, then queries the library like VideosSelectionLoader. */
    private static final class TaggedVideosLoader extends CursorLoader {
        private final boolean mLikedOnly;
        private final List<Long> mCategoryIds;

        TaggedVideosLoader(Context context, Uri uri, String[] projection, String sortOrder,
                           boolean likedOnly, List<Long> categoryIds) {
            super(context, uri, projection, null, null, sortOrder);
            mLikedOnly = likedOnly;
            mCategoryIds = categoryIds;
        }

        @Override
        public Cursor loadInBackground() {
            // videos added to the library since may have a category name in their file name
            CategoryAutoTagger.syncLibrary(getContext());
            Set<String> paths = VideoTagsDb.INSTANCE.findPaths(getContext(), mLikedOnly, mCategoryIds);
            StringBuilder selection = new StringBuilder(VideoStore.Video.VideoColumns._ID)
                    .append(" IN (").append(libraryIds(getContext(), paths)).append(')');
            if (LoaderUtils.mustHideUserHiddenObjects())
                selection.append(" AND ").append(LoaderUtils.HIDE_USER_HIDDEN_FILTER);
            setSelection(selection.toString());
            return super.loadInBackground();
        }
    }
}
