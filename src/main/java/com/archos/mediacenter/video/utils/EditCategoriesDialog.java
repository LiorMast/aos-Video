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

package com.archos.mediacenter.video.utils;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.archos.mediacenter.video.R;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Edit categories dialog of one video or of several together: one pill per category, solid if all the
 * videos have it (tapping takes it off all of them), an outline otherwise (tapping gives it to all of them),
 * with how many have it if only some do. A tap applies at once, in the background; a category left without
 * videos disappears. The search field filters the pills, a long press on one opens the category's settings,
 * and New category makes one for the videos. Used from the main thread.
 */
public final class EditCategoriesDialog {

    public interface Listener {
        /** The videos were given a category or lost one. */
        void onCategoriesChanged();

        /** The dialog is gone and its last change is made. */
        void onClosed();
    }

    private static final int MAX_NAME_LENGTH = 40;
    // of the pills while a change of many videos runs
    private static final float BUSY_ALPHA = 0.4f;

    private final Activity mActivity;
    private final Context mAppContext;
    private final List<String> mPaths;
    private final CharSequence mTitle;
    private final CharSequence mMessage;
    private final Listener mListener;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();

    // most used first, and in the same order while the dialog is open so that a tapped pill does not move
    private List<VideoTagsDb.Category> mCategories = new ArrayList<>();
    // how many of the videos are in each category
    private Map<Long, Integer> mCounts = new HashMap<>();
    // the one shown now: the pills or the name of a new category
    private AlertDialog mDialog;
    // of the dialog with the pills, null while it is not shown
    private ChipGroup mPills;
    private EditText mSearch;
    private TextView mNoMatch;
    private int mRunning;
    private boolean mClosed;

    /**
     * @param paths the videos, as VideoTagsDb knows them
     * @param message shown above the pills, null for none
     */
    public EditCategoriesDialog(Activity activity, Collection<String> paths, CharSequence title,
                                CharSequence message, Listener listener) {
        mActivity = activity;
        mAppContext = activity.getApplicationContext();
        mPaths = new ArrayList<>(new LinkedHashSet<>(paths));
        mTitle = title;
        mMessage = message;
        mListener = listener;
    }

    /** Opens it, or New category if there is no category yet. To call once. */
    public void show() {
        run(null, this::showPills);
    }

    /** Reads the categories again, e.g. when the page comes back from a category's settings. */
    public void refresh() {
        if (mPills != null) run(null, this::fillPills);
    }

    /** @return the categories that all the videos are in, as they are shown */
    public Set<Long> getCategoriesOfAll() {
        Set<Long> ofAll = new HashSet<>();
        for (VideoTagsDb.Category category : mCategories) if (isOfAll(category)) ofAll.add(category.id);
        return ofAll;
    }

    private boolean isOfAll(VideoTagsDb.Category category) {
        return mCounts.getOrDefault(category.id, 0) == mPaths.size();
    }

    /** Closes it, e.g. when the page stops. */
    public void dismiss() {
        AlertDialog dialog = mDialog;
        close();
        if (dialog != null) dialog.dismiss();
    }

    // changes the videos (null: nothing to change) and reads the categories in the background, then shows them
    private void run(Runnable change, Runnable show) {
        if (mClosed) return;
        mRunning++;
        mWorker.execute(() -> {
            if (change != null) change.run();
            List<VideoTagsDb.Category> all = VideoTagsDb.INSTANCE.getAllCategories(mAppContext);
            Map<Long, Integer> counts = VideoTagsDb.INSTANCE.getVideoCounts(mAppContext, mPaths);
            mMain.post(() -> {
                mRunning--;
                mCategories = inShownOrder(all);
                mCounts = counts;
                if (change != null) mListener.onCategoriesChanged();
                if (!mClosed) show.run();
                else if (mRunning == 0) finish();
            });
        });
    }

    // the ones shown stay where they are, with their names of now; a deleted one goes
    private List<VideoTagsDb.Category> inShownOrder(List<VideoTagsDb.Category> all) {
        if (mCategories.isEmpty()) return all;
        Map<Long, VideoTagsDb.Category> byId = new LinkedHashMap<>();
        for (VideoTagsDb.Category category : all) byId.put(category.id, category);
        List<VideoTagsDb.Category> ordered = new ArrayList<>();
        for (VideoTagsDb.Category shown : mCategories) {
            VideoTagsDb.Category category = byId.remove(shown.id);
            if (category != null) ordered.add(category);
        }
        ordered.addAll(byId.values());
        return ordered;
    }

    private void showPills() {
        if (mCategories.isEmpty()) {
            showNewCategory();
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(mActivity);
        View content = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_video_categories, null);
        mSearch = content.findViewById(R.id.dialog_category_search);
        mPills = content.findViewById(R.id.dialog_category_chips);
        mNoMatch = content.findViewById(R.id.dialog_category_no_match);
        if (mMessage != null) {
            TextView message = content.findViewById(R.id.dialog_category_message);
            message.setText(mMessage);
            message.setVisibility(View.VISIBLE);
        }
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                fillPills();
            }
        });
        fillPills();
        mDialog = builder
                .setTitle(mTitle)
                .setView(content)
                .setNeutralButton(R.string.video_tags_new_category, (dialog, which) -> showNewCategory())
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(this::onDismissed)
                .create();
        // the keyboard only comes when the search field is tapped (the pills then scroll to make room)
        mDialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        mDialog.show();
    }

    private void fillPills() {
        if (mPills == null) return;
        String query = mSearch.getText().toString();
        mPills.removeAllViews();
        for (VideoTagsDb.Category category : mCategories) {
            if (!CategoryNameMatcher.nameContains(category.name, query)) continue;
            Integer count = mCounts.get(category.id);
            boolean all = isOfAll(category);
            String text = all || count == null ? category.name
                    : mActivity.getString(R.string.video_tags_pill_some, category.name, count, mPaths.size());
            View pill = CategoryPills.add(mPills, text, all,
                    mActivity.getString(all ? R.string.video_tags_pill_remove : R.string.video_tags_pill_add, text),
                    v -> toggle(category, all));
            CategoryPills.openSettingsOnLongPress(pill, category.id);
        }
        mPills.animate().alpha(mRunning > 0 ? BUSY_ALPHA : 1);
        boolean searching = !CategoryNameMatcher.normalize(query).isEmpty();
        mNoMatch.setVisibility(searching && mPills.getChildCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void toggle(VideoTagsDb.Category category, boolean remove) {
        if (mRunning > 0) return; // the pills don't show yet what the change makes
        run(() -> {
            if (remove) VideoTagsDb.INSTANCE.removeFromCategory(mAppContext, mPaths, category.id);
            else VideoTagsDb.INSTANCE.addToCategory(mAppContext, mPaths, category.name);
        }, this::fillPills);
        mPills.animate().alpha(BUSY_ALPHA);
    }

    private void showNewCategory() {
        mPills = null;
        EditText name = new EditText(mActivity);
        name.setSingleLine(true);
        name.setHint(R.string.video_tags_category_name);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_NAME_LENGTH)});
        int margin = mActivity.getResources().getDimensionPixelSize(R.dimen.video_info_margin_half);
        FrameLayout frame = new FrameLayout(mActivity);
        frame.setPadding(margin * 2, margin, margin * 2, 0);
        frame.addView(name);
        mDialog = new AlertDialog.Builder(mActivity)
                .setTitle(R.string.video_tags_new_category)
                .setMessage(R.string.video_tags_new_category_hint)
                .setView(frame)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> create(name.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(this::onDismissed)
                .show();
        name.requestFocus();
    }

    private void create(String name) {
        if (name.trim().isEmpty()) return;
        mDialog = null; // the pills come back once the category is there
        mCategories = new ArrayList<>();
        run(() -> {
            VideoTagsDb.INSTANCE.addToCategory(mAppContext, mPaths, name);
            // the other videos having the name in their file name get it too
            new Thread(() -> CategoryAutoTagger.syncLibrary(mAppContext)).start();
        }, this::showPills);
    }

    // a dialog opened from another one's button is shown before that one is dismissed
    private void onDismissed(DialogInterface dialog) {
        if (mDialog == dialog) close();
    }

    private void close() {
        if (mClosed) return;
        mClosed = true;
        mDialog = null;
        mPills = null;
        if (mRunning == 0) finish();
    }

    private void finish() {
        mWorker.shutdown();
        mListener.onClosed();
    }
}
