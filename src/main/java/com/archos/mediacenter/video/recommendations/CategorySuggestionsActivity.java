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
import android.os.Handler;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.PluralsRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.CategoryPills;
import com.archos.mediacenter.video.utils.EditCategoriesDialog;
import com.archos.mediacenter.video.utils.MiscUtils;
import com.archos.mediacenter.video.utils.ThemeManager;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The page to review the suggested categories (CategorySuggestions): the library videos without categories,
 * the ones that have some, and the ones that got theirs automatically, in groups of videos that are alike.
 * What is chosen for a group applies to its ticked videos, which stay together until each of their suggestions
 * was given or refused; the rest of the page stays as it is until it is opened again or another list is chosen.
 */
public class CategorySuggestionsActivity extends AppCompatActivity implements ReviewGroupsAdapter.Page {

    // the lists, in the order of their tabs
    private static final int WITHOUT = 0;
    private static final int WITH = 1;
    private static final int ADDED = 2;

    private static final int PROGRESS_INTERVAL_MS = 300;
    // how long a change can be taken back: a whole group may have changed
    static final int UNDO_MS = 8000;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mShowProgress = this::showProgress;
    private TabLayout mTabs;
    private View mProgress;
    private TextView mMessage;
    private ReviewGroupsAdapter mAdapter;
    private EditCategoriesDialog mDialog;
    // null while it is worked out, and what cancels that
    private CategorySuggestions.Review mReview;
    private Runnable mCancel = () -> { };
    // whether something was changed since
    private boolean mChanged;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager themeManager = ThemeManager.getInstance(this);
        setTheme(themeManager.isBlackTheme() ? R.style.ArchosThemeBlack : R.style.ArchosThemeBlue);
        super.onCreate(savedInstanceState);
        themeManager.applyWindowTheme(this);
        setContentView(R.layout.category_suggestions_activity);
        MiscUtils.applySystemWindowInsets(findViewById(R.id.root), true, (v, left, top, right, bottom) ->
                v.setPadding(left, top, right, bottom));
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        mProgress = findViewById(R.id.progress);
        mMessage = findViewById(R.id.message);
        mAdapter = new ReviewGroupsAdapter(this, this);
        ((RecyclerView) findViewById(R.id.suggestion_groups)).setAdapter(mAdapter);

        mTabs = findViewById(R.id.tabs);
        mTabs.addTab(mTabs.newTab());
        mTabs.addTab(mTabs.newTab());
        mTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                if (mChanged) load();
                else show();
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        SwitchCompat automatic = findViewById(R.id.automatic);
        automatic.setChecked(CategorySuggestions.isAutomatic(this));
        automatic.setOnCheckedChangeListener((view, checked) -> {
            CategorySuggestions.setAutomatic(this, checked);
            if (checked) addAutomatically();
        });
        setUpGroupSize();
        load();
    }

    private void setUpGroupSize() {
        TextView text = findViewById(R.id.group_size_text);
        SeekBar slider = findViewById(R.id.group_size);
        slider.setMax(CategorySuggestions.MAX_GROUP_SIZE - CategorySuggestions.MIN_GROUP_SIZE);
        slider.setProgress(CategorySuggestions.getGroupSize(this) - CategorySuggestions.MIN_GROUP_SIZE);
        text.setText(getString(R.string.category_suggestions_group_size, getSize(slider)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                text.setText(getString(R.string.category_suggestions_group_size, getSize(bar)));
                if (fromUser && !bar.isPressed()) choose(bar); // with a key: there is nothing to let go of
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                choose(bar);
            }

            private void choose(SeekBar bar) {
                if (getSize(bar) == CategorySuggestions.getGroupSize(bar.getContext())) return;
                CategorySuggestions.setGroupSize(bar.getContext(), getSize(bar));
                load();
            }
        });
    }

    // a slider starts at 0 on old Androids
    private static int getSize(SeekBar slider) {
        return slider.getProgress() + CategorySuggestions.MIN_GROUP_SIZE;
    }

    private void load() {
        mCancel.run();
        mReview = null;
        mChanged = false;
        show();
        mCancel = CategorySuggestions.loadReview(this, review -> {
            mReview = review;
            show();
        });
    }

    private void addAutomatically() {
        // asked for before the review, so it is done when the review is worked out
        CategorySuggestions.addAutomatically(this, added -> {
            if (!isDestroyed()) Snackbar.make(mTabs, added == 0 ? getString(R.string.category_suggestions_none_sure)
                    : getResources().getQuantityString(R.plurals.category_suggestions_added, added, added), Snackbar.LENGTH_LONG).show();
        });
        load();
    }

    private List<ReviewGroup> getGroups(int list) {
        return list == WITHOUT ? mReview.withoutCategories : list == WITH ? mReview.withCategories : mReview.added;
    }

    private void show() {
        boolean loading = mReview == null;
        mHandler.removeCallbacks(mShowProgress);
        mProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (loading) {
            mAdapter.set(Collections.emptyList());
            showProgress();
            for (int list : new int[]{WITHOUT, WITH}) if (mTabs.getTabAt(list).getText() == null) showCount(list, 0);
            return;
        }
        TextView text = findViewById(R.id.readings);
        text.setVisibility(mReview.readings.isEmpty() ? View.GONE : View.VISIBLE);
        text.setText(mReview.readings.stream().map(reading -> getString(reading.text, reading.done, reading.total))
                .collect(Collectors.joining("\n")));
        // stays while it is empty, for the last change to be taken back
        if (mTabs.getTabCount() == ADDED && !mReview.added.isEmpty()) mTabs.addTab(mTabs.newTab(), false);
        for (int list = 0; list < mTabs.getTabCount(); list++) {
            int videos = 0;
            for (ReviewGroup group : getGroups(list)) if (!group.suggestions.isEmpty()) videos += group.videos.size();
            showCount(list, videos);
        }
        List<ReviewGroup> groups = getGroups(mTabs.getSelectedTabPosition());
        mAdapter.set(groups);
        mMessage.setText(groups.isEmpty() ? getString(R.string.category_suggestions_none) : "");
    }

    private void showCount(int list, int videos) {
        mTabs.getTabAt(list).setText(getString(list == WITHOUT ? R.string.category_suggestions_without
                : list == WITH ? R.string.category_suggestions_with : R.string.category_suggestions_review, videos));
    }

    // the first time takes long enough to tell how far it is
    private void showProgress() {
        CategorySuggestions.Progress progress = CategorySuggestions.getProgress();
        mMessage.setText(progress == null ? "" : getString(progress.text, progress.done, progress.total));
        mHandler.postDelayed(mShowProgress, PROGRESS_INTERVAL_MS);
    }

    @Override
    public CharSequence getTitle(ReviewGroup group) {
        int videos = group.videos.size();
        String title = getResources().getQuantityString(group.suggestions.isEmpty() ? R.plurals.category_suggestions_unknown
                : R.plurals.category_suggestions_group, videos, videos, group.ticked.size());
        if (mTabs.getSelectedTabPosition() != ADDED) return title;
        String categories = group.suggestions.stream().map(category -> category.name).collect(Collectors.joining(", "));
        return getString(R.string.category_suggestions_in, categories, title);
    }

    @Override
    public void addPills(ChipGroup pills, ReviewGroup group) {
        if (mTabs.getSelectedTabPosition() == ADDED) {
            addPill(pills, R.string.category_suggestions_keep, v -> change(group, R.plurals.category_suggestions_kept, null,
                    context -> VideoTagsDb.INSTANCE.keepAutomatic(context, group.ticked)));
            addPill(pills, R.string.category_suggestions_remove, v -> change(group, R.plurals.category_suggestions_removed, null,
                    context -> VideoTagsDb.INSTANCE.removeAutomatic(context, group.ticked)));
            return;
        }
        for (VideoTagsDb.Category category : group.suggestions) {
            Set<Long> given = VideoTagsDb.linkedFrom(mReview.links, category.id);
            given.add(category.id);
            Chip pill = CategoryPills.add(pills, getString(R.string.category_suggestions_add, category.name), false,
                    getString(R.string.video_tags_pill_add, category.name),
                    v -> change(group, group.withoutSuggestions(given), R.plurals.category_suggestions_given, category.name,
                            context -> VideoTagsDb.INSTANCE.give(context, group.ticked, category.id)));
            CategoryPills.addCross(pill, getString(R.string.category_suggestions_refuse_one, category.name),
                    v -> change(group, group.withoutSuggestions(Collections.singleton(category.id)),
                            R.plurals.category_suggestions_refused_one, category.name,
                            context -> VideoTagsDb.INSTANCE.refuse(context, toTicked(group, Collections.singletonList(category)))));
            CategoryPills.openSettingsOnLongPress(pill, category.id);
        }
        addPill(pills, R.string.category_suggestions_other, v -> editCategories(group));
        if (!group.suggestions.isEmpty())
            addPill(pills, R.string.category_suggestions_refuse, v -> change(group, R.plurals.category_suggestions_refused, null,
                    context -> VideoTagsDb.INSTANCE.refuse(context, toTicked(group, group.suggestions))));
    }

    private void addPill(ChipGroup pills, int text, View.OnClickListener onClick) {
        CategoryPills.add(pills, getString(text), false, getString(text), onClick);
    }

    /** @return these categories by ticked video */
    private static Map<String, List<Long>> toTicked(ReviewGroup group, List<VideoTagsDb.Category> categories) {
        List<Long> ids = categories.stream().map(category -> category.id).collect(Collectors.toList());
        Map<String, List<Long>> byVideo = new HashMap<>();
        for (String path : group.ticked) byVideo.put(path, ids);
        return byVideo;
    }

    /** Changes the ticked videos of the group, which then leave it. */
    private void change(ReviewGroup group, @PluralsRes int done, String category, Function<Context, VideoTagsDb.Undo> change) {
        change(group, group.withoutTicked(), done, category, change);
    }

    /**
     * Changes the ticked videos of the group in the background.
     * @param rest what takes the place of the group
     * @param done what to tell then, with how many videos there are and the category if any
     */
    private void change(ReviewGroup group, List<ReviewGroup> rest, @PluralsRes int done, String category,
                        Function<Context, VideoTagsDb.Undo> change) {
        CategorySuggestions.Review review = mReview;
        List<ReviewGroup> groups = getGroups(mTabs.getSelectedTabPosition());
        int place = groups.indexOf(group);
        int videos = group.ticked.size();
        String text = getResources().getQuantityString(done, videos, videos, category);
        replace(groups, group, rest);
        CategorySuggestions.change(this, change, undo -> {
            if (isDestroyed()) return;
            if (undo == null) { // e.g. the category was deleted meanwhile
                load();
                return;
            }
            Snackbar.make(mTabs, text, UNDO_MS).setAction(R.string.category_suggestions_undo, v -> {
                CategorySuggestions.change(this, context -> {
                    VideoTagsDb.INSTANCE.undo(context, undo);
                    return undo;
                }, undone -> { });
                if (review != mReview || !groups.containsAll(rest)) {
                    load();
                    return;
                }
                // only this group: others may have changed since
                int now = rest.isEmpty() ? Math.min(place, groups.size()) : groups.indexOf(rest.get(0));
                groups.removeAll(rest);
                groups.add(now, group);
                show();
            }).show();
        });
    }

    private void replace(List<ReviewGroup> groups, ReviewGroup group, List<ReviewGroup> rest) {
        int place = groups.indexOf(group);
        groups.remove(place);
        groups.addAll(place, rest);
        mChanged = true;
        show();
    }

    private void editCategories(ReviewGroup group) {
        if (mDialog != null) return;
        List<ReviewGroup> groups = getGroups(mTabs.getSelectedTabPosition());
        Set<String> paths = group.ticked;
        mDialog = new EditCategoriesDialog(this, paths, getResources().getQuantityString(R.plurals.video_tags_categories_of,
                paths.size(), paths.size()), null, new EditCategoriesDialog.Listener() {
            private boolean mEdited;

            @Override
            public void onCategoriesChanged() {
                mEdited = true;
            }

            @Override
            public void onClosed() {
                Set<Long> given = mDialog.getCategoriesOfAll();
                mDialog = null;
                if (mEdited && !isDestroyed()) replace(groups, group, group.withoutSuggestions(given));
            }
        });
        mDialog.show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // a category may have been renamed or deleted on its settings meanwhile
        if (mDialog != null) mDialog.refresh();
    }

    @Override
    protected void onStop() {
        if (mDialog != null) mDialog.dismiss();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        mCancel.run();
        mHandler.removeCallbacks(mShowProgress);
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
