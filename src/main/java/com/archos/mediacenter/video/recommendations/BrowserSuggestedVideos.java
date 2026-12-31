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
import android.database.Cursor;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.PluralsRes;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.Loader;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.CursorAdapterByVideo;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediacenter.video.utils.VideoUtils;
import com.google.android.material.snackbar.Snackbar;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The videos that may belong to one category, the likeliest first, to approve or deny one by one or several at
 * a time. What the user decides tells more about the others: a moment later the page looks again, and adds what
 * it finds at the end. That is what fills a new category, whose first videos bring only a few others.
 */
public final class BrowserSuggestedVideos extends BrowserByRankedVideos {

    private static final String ARG_CATEGORY = "category_id";
    private static final int PROGRESS_INTERVAL_MS = 300;
    // after the last change: the user goes on with the next videos meanwhile
    private static final int LOOK_AGAIN_MS = 1500;

    // apart, so that a change doesn't wait for the search
    private static final Worker sChanges = new Worker(Thread.NORM_PRIORITY);
    private static final Worker sSearches = new Worker(Thread.NORM_PRIORITY - 1);

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mShowProgress = this::showProgress;
    private final Runnable mLookAgain = this::lookAgain;
    private Runnable mCancelSearch = () -> { };
    private long mCategoryId;
    private String mCategoryName = "";
    private boolean mLoaded;

    static BrowserSuggestedVideos forCategory(long categoryId) {
        Bundle args = new Bundle();
        args.putLong(ARG_CATEGORY, categoryId);
        BrowserSuggestedVideos page = new BrowserSuggestedVideos();
        page.setArguments(args);
        return page;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mCategoryId = requireArguments().getLong(ARG_CATEGORY);
    }

    @Override
    protected Ranker createRanker() {
        long categoryId = mCategoryId;
        return new Ranker() {
            @Override
            public List<Long> rank(Context context, String filter, int limit) {
                return CategorySuggestions.forCategory(context, categoryId, filter, limit);
            }

            @Override
            public List<Long> keep(Context context, List<Long> ids) {
                Set<String> decided = VideoTagsDb.INSTANCE.findDecidedPaths(context, categoryId);
                Map<Long, String> paths = Recommendations.readPaths(context, ids);
                return ids.stream().filter(id -> !decided.contains(paths.get(id))).collect(Collectors.toList());
            }
        };
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        showProgress();
    }

    // the first time takes long enough to tell how far it is
    private void showProgress() {
        CategorySuggestions.Progress progress = CategorySuggestions.getProgress();
        TextView text = requireView().findViewById(R.id.empty_view_text);
        text.setText(progress == null ? getString(R.string.loading) : getString(progress.text, progress.done, progress.total));
        mHandler.postDelayed(mShowProgress, PROGRESS_INTERVAL_MS);
    }

    @Override
    public void onLoadFinished(Loader<Cursor> loader, Cursor cursor) {
        mHandler.removeCallbacks(mShowProgress);
        mLoaded = true;
        super.onLoadFinished(loader, cursor);
    }

    @Override
    public void onResume() {
        // it may have been renamed or deleted on its settings meanwhile
        VideoTagsDb.Category category = VideoTagsDb.INSTANCE.getAllCategories(requireContext()).stream()
                .filter(one -> one.id == mCategoryId).findFirst().orElse(null);
        if (category != null) mCategoryName = category.name;
        super.onResume();
        if (category == null) requireActivity().finish();
        else if (mLoaded) lookAgainSoon(); // a details page gives and refuses categories too
    }

    @Override
    public void onDestroyView() {
        mHandler.removeCallbacksAndMessages(null);
        mCancelSearch.run();
        super.onDestroyView();
    }

    @Override
    public void onVideoTagsChanged() {
        reload();
        lookAgainSoon();
    }

    private void reload() {
        LoaderManager.getInstance(this).restartLoader(0, null, this);
    }

    private void lookAgainSoon() {
        mHandler.removeCallbacks(mLookAgain);
        mHandler.postDelayed(mLookAgain, LOOK_AGAIN_MS);
    }

    private void lookAgain() {
        mCancelSearch.run();
        Context context = requireContext().getApplicationContext();
        Ranking ranking = getSource();
        Conditions conditions = getConditions();
        mCancelSearch = sSearches.load(() -> ranking.findMore(context, conditions), false, found -> {
            if (found) reload();
        });
    }

    private void approve(Collection<String> paths) {
        long id = mCategoryId;
        decide(paths, R.plurals.category_suggestions_given, context -> VideoTagsDb.INSTANCE.give(context, paths, id));
    }

    private void deny(Collection<String> paths) {
        List<Long> id = Collections.singletonList(mCategoryId);
        decide(paths, R.plurals.category_suggestions_refused_one, context -> VideoTagsDb.INSTANCE.refuse(context,
                paths.stream().collect(Collectors.toMap(path -> path, path -> id, (one, same) -> one))));
    }

    /** @param done what to tell then, with how many videos there are and the category */
    private void decide(Collection<String> paths, @PluralsRes int done, Function<Context, VideoTagsDb.Undo> change) {
        String text = getResources().getQuantityString(done, paths.size(), paths.size(), mCategoryName);
        change(change, undo -> Snackbar.make(requireView(), text, CategorySuggestionsActivity.UNDO_MS)
                .setAction(R.string.category_suggestions_undo, v -> change(context -> {
                    VideoTagsDb.INSTANCE.undo(context, undo);
                    return undo;
                }, undone -> { }))
                .show());
    }

    /**
     * Changes the categories of videos in the background, then shows the ones that are left.
     * @param done gets what takes it back, unless nothing was done
     */
    private void change(Function<Context, VideoTagsDb.Undo> change, Consumer<VideoTagsDb.Undo> done) {
        Context context = requireContext().getApplicationContext();
        sChanges.load(() -> change.apply(context), null, undo -> {
            if (getView() == null) return;
            onVideoTagsChanged();
            if (undo != null) done.accept(undo);
        });
    }

    @Override
    protected CursorAdapterByVideo createAdapter(Context context, Cursor cursor) {
        boolean inGrid = mViewMode == VideoUtils.VIEW_MODE_GRID || mViewMode == VideoUtils.VIEW_MODE_GRID_SHORT;
        return new SuggestedVideosAdapter(context, cursor, inGrid, () -> !mMultiplePositionEnabled,
                video -> approve(Collections.singletonList(video.getFilePath())),
                video -> deny(Collections.singletonList(video.getFilePath())));
    }

    @Override
    public void enableMultiple(int position, boolean toggle) {
        super.enableMultiple(position, toggle);
        mArchosGridView.invalidateViews(); // the bar decides now
    }

    @Override
    public void addSelectionActions(Menu menu, int group) {
        menu.add(group, R.string.category_suggested_approve, 0, R.string.category_suggested_approve)
                .setIcon(R.drawable.ic_menu_approve).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(group, R.string.category_suggested_deny, 0, R.string.category_suggested_deny)
                .setIcon(R.drawable.ic_menu_close).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
    }

    @Override
    public boolean onSelectionAction(int actionId, List<Video> videos) {
        List<String> paths = videos.stream().map(Video::getFilePath).collect(Collectors.toList());
        if (actionId == R.string.category_suggested_approve) approve(paths);
        else if (actionId == R.string.category_suggested_deny) deny(paths);
        else return false;
        return true;
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.category_suggested_for, mCategoryName);
    }

    @Override
    protected int getOwnOrderLabel() {
        return R.string.category_suggested_sort;
    }

    @Override
    protected int getNoneMessage() {
        return R.string.category_suggested_none;
    }
}
