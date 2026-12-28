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

package com.archos.mediacenter.video.browser;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.util.Pair;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.recommendations.CategorySuggestionsActivity;
import com.archos.mediacenter.video.utils.CategoryNameMatcher;
import com.archos.mediacenter.video.utils.CategoryPills;
import com.archos.mediacenter.video.utils.VideoCategoriesActivity;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediacenter.video.utils.VideoTagsFilter;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.MaterialDatePicker;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * The filter drawer of a page showing videos (a library, a folder), opened from its right edge or its
 * filter icon: liked only, the videos in every one of the chosen categories, or the ones in no category
 * (VideoTagsFilter), and in a library the ones added between two days, applied as soon as they are chosen. The categories applied are remembered as the
 * recent ones when the drawer closes, and shown first.
 */
public final class VideoTagsFilterDrawer {

    /** Called each time the filter changes, for the page to show the videos it keeps. */
    public interface Listener {
        void onFilterChanged();
    }

    // ids of the categories applied, most recent first (in the default preferences, not in VideoTagsDb)
    private static final String PREF_RECENT_CATEGORIES = "video_tags_recent_categories";
    private static final int MAX_RECENT_CATEGORIES = 6;
    // the panel's width, unless that is more than this share of the page
    private static final int PANEL_WIDTH_DP = 440;
    private static final float MAX_PANEL_SHARE = 0.9f;
    // the date picker, among the fragments of the page
    private static final String DATE_PICKER = "video_tags_date_picker";

    private final Fragment mHost;
    private final VideoTagsFilter mFilter;
    private final Listener mListener;
    private final DrawerLayout mDrawer;
    private final View mPanel;
    private final SwitchCompat mLikedOnly;
    private final SwitchCompat mUncategorized;
    private final Button mAddedRange;
    private final View mAddedClear;
    private final TextView mNoCategories;
    private final EditText mSearch;
    private final TextView mNoMatch;
    private final View mRecentTitle;
    private final ChipGroup mRecentPills;
    private final ChipGroup mPills;
    // the back key closes the drawer while it is open
    private final OnBackPressedCallback mBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            close();
        }
    };
    private boolean mBackRegistered;
    private List<VideoTagsDb.Category> mAll = new ArrayList<>();
    private List<VideoTagsDb.Category> mRecent = new ArrayList<>();
    // while the switches are set from the filter, their listeners do nothing
    private boolean mBinding;

    private VideoTagsFilterDrawer(Fragment host, View content, VideoTagsFilter filter, Listener listener) {
        mHost = host;
        mFilter = filter;
        mListener = listener;
        Context context = content.getContext();
        mDrawer = new DrawerLayout(context);
        mDrawer.addView(content, new DrawerLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        mPanel = LayoutInflater.from(context).inflate(R.layout.video_tags_filter_drawer, mDrawer, false);
        float density = context.getResources().getDisplayMetrics().density;
        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(Math.round(PANEL_WIDTH_DP * density), Math.round(screenWidth * MAX_PANEL_SHARE));
        mDrawer.addView(mPanel, new DrawerLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, GravityCompat.END));

        mLikedOnly = mPanel.findViewById(R.id.filter_liked_only);
        mUncategorized = mPanel.findViewById(R.id.filter_uncategorized);
        mAddedRange = mPanel.findViewById(R.id.filter_added_range);
        mAddedClear = mPanel.findViewById(R.id.filter_added_clear);
        mNoCategories = mPanel.findViewById(R.id.filter_no_categories);
        mSearch = mPanel.findViewById(R.id.filter_search);
        mNoMatch = mPanel.findViewById(R.id.filter_no_match);
        mRecentTitle = mPanel.findViewById(R.id.filter_recent_title);
        mRecentPills = mPanel.findViewById(R.id.filter_recent_chips);
        mPills = mPanel.findViewById(R.id.filter_chips);

        mLikedOnly.setOnCheckedChangeListener((b, checked) -> {
            if (mBinding) return;
            mFilter.setLikedOnly(checked);
            changed();
        });
        mUncategorized.setOnCheckedChangeListener((b, checked) -> {
            if (mBinding) return;
            mFilter.setUncategorized(checked);
            changed();
        });
        mAddedRange.setOnClickListener(v -> pickAddedDays());
        mAddedClear.setOnClickListener(v -> {
            mFilter.setAdded(null, null);
            changed();
        });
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
        // the pills already follow the text: the search key only puts the keyboard away
        mSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            return true;
        });
        mPanel.findViewById(R.id.filter_clear).setOnClickListener(v -> {
            mFilter.clear();
            mSearch.setText("");
            changed();
        });
        // a category deleted there leaves the filter in refresh, when the page resumes
        mPanel.findViewById(R.id.filter_settings).setOnClickListener(v ->
                mHost.startActivity(new Intent(mHost.requireContext(), VideoCategoriesActivity.class)));
        mPanel.findViewById(R.id.filter_suggestions).setOnClickListener(v ->
                mHost.startActivity(new Intent(mHost.requireContext(), CategorySuggestionsActivity.class)));

        mDrawer.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(@NonNull View drawerView) {
                registerBack();
                mBack.setEnabled(true);
            }

            @Override
            public void onDrawerClosed(@NonNull View drawerView) {
                mBack.setEnabled(false);
                hideKeyboard();
                rememberRecent();
            }
        });
        refresh(false);
    }

    /**
     * Puts the page's view in a drawer layout with the filter panel at its right.
     * @param content the page's own view
     * @param filter the page's filter, which the drawer changes
     * @return the drawer, whose view (getView) the page returns from onCreateView
     */
    public static VideoTagsFilterDrawer wrap(Fragment host, View content, VideoTagsFilter filter, Listener listener) {
        return new VideoTagsFilterDrawer(host, content, filter, listener);
    }

    public View getView() {
        return mDrawer;
    }

    /** Offers the days the videos were added to the library too: for a page that only shows videos of the library. */
    public void showDateAdded() {
        mPanel.findViewById(R.id.filter_added).setVisibility(View.VISIBLE);
        // a picker left open when the device was turned lost its listener
        Fragment picker = mHost.getChildFragmentManager().findFragmentByTag(DATE_PICKER);
        if (picker instanceof MaterialDatePicker) listenTo((MaterialDatePicker<?>) picker);
    }

    private void pickAddedDays() {
        FragmentManager fragments = mHost.getChildFragmentManager();
        if (fragments.isStateSaved() || fragments.findFragmentByTag(DATE_PICKER) != null) return;
        long today = MaterialDatePicker.todayInUtcMilliseconds();
        MaterialDatePicker.Builder<Pair<Long, Long>> builder = MaterialDatePicker.Builder.dateRangePicker()
                .setTheme(R.style.VideoTagsDatePickerTheme)
                .setTitleText(R.string.video_tags_added)
                .setCalendarConstraints(new CalendarConstraints.Builder()
                        .setEnd(today)
                        .setValidator(DateValidatorPointBackward.now())
                        .build());
        if (mFilter.getAddedFirst() != null)
            builder.setSelection(new Pair<>(toUtcMillis(mFilter.getAddedFirst()), toUtcMillis(mFilter.getAddedLast())));
        MaterialDatePicker<Pair<Long, Long>> picker = builder.build();
        listenTo(picker);
        picker.show(fragments, DATE_PICKER);
    }

    private void listenTo(MaterialDatePicker<?> picker) {
        picker.addOnPositiveButtonClickListener(days -> {
            Pair<?, ?> range = (Pair<?, ?>) days;
            mFilter.setAdded(fromUtcMillis((Long) range.first), fromUtcMillis((Long) range.second));
            changed();
        });
    }

    // the picker gives and takes a day as its midnight in UTC, whatever the time zone
    private static long toUtcMillis(LocalDate day) {
        return TimeUnit.DAYS.toMillis(day.toEpochDay());
    }

    private static LocalDate fromUtcMillis(long millis) {
        return LocalDate.ofEpochDay(TimeUnit.MILLISECONDS.toDays(millis));
    }

    public void open() {
        refresh();
        mDrawer.openDrawer(GravityCompat.END);
    }

    public void close() {
        mDrawer.closeDrawer(GravityCompat.END);
    }

    public boolean isOpen() {
        return mDrawer.isDrawerOpen(GravityCompat.END);
    }

    /**
     * Reads the categories again, e.g. when the page comes back from the Category settings screen, and
     * drops the deleted ones from the filter (the page is told if that changes it).
     */
    public void refresh() {
        refresh(true);
    }

    // the page is not told while it makes its view: it reads the filter then anyway
    private void refresh(boolean tell) {
        if (!mHost.isAdded()) return;
        Context context = mHost.requireContext();
        mAll = VideoTagsDb.INSTANCE.getAllCategories(context);
        mRecent = recentCategories(context, mAll);
        boolean dropped = mFilter.retainExisting(context);
        bind();
        if (dropped && tell) mListener.onFilterChanged();
    }

    // the drawer shows the filter as it now is, and the page shows the videos it keeps
    private void changed() {
        bind();
        mListener.onFilterChanged();
    }

    private void bind() {
        mBinding = true;
        mLikedOnly.setChecked(mFilter.isLikedOnly());
        mUncategorized.setChecked(mFilter.isUncategorized());
        mBinding = false;
        String added = mFilter.addedLabel(mPanel.getContext());
        mAddedRange.setText(added != null ? added : mPanel.getContext().getString(R.string.video_tags_added_any));
        mAddedClear.setVisibility(added != null ? View.VISIBLE : View.GONE);
        boolean none = mAll.isEmpty();
        mNoCategories.setVisibility(none ? View.VISIBLE : View.GONE);
        mSearch.setVisibility(none ? View.GONE : View.VISIBLE);
        fillPills();
    }

    /**
     * Pills of the categories whose name contains the search text: solid white with a minus if chosen,
     * white outline with a plus otherwise. The recent ones come first in their own row. A long press
     * opens the category's settings.
     */
    private void fillPills() {
        String query = mSearch.getText().toString();
        mPills.removeAllViews();
        mRecentPills.removeAllViews();
        for (VideoTagsDb.Category category : mRecent) addPill(mRecentPills, category, query);
        for (VideoTagsDb.Category category : mAll) addPill(mPills, category, query);
        int recentVisibility = mRecentPills.getChildCount() > 0 ? View.VISIBLE : View.GONE;
        mRecentTitle.setVisibility(recentVisibility);
        mRecentPills.setVisibility(recentVisibility);
        boolean searching = !CategoryNameMatcher.normalize(query).isEmpty();
        mNoMatch.setVisibility(searching && mPills.getChildCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void addPill(ChipGroup group, VideoTagsDb.Category category, String query) {
        if (!CategoryNameMatcher.nameContains(category.name, query)) return;
        final boolean in = mFilter.hasCategory(category.id);
        Chip pill = CategoryPills.add(group, category.name, in,
                mHost.getString(in ? R.string.video_tags_pill_remove : R.string.video_tags_pill_add, category.name), v -> {
                    mFilter.toggleCategory(category.id);
                    changed();
                });
        CategoryPills.openSettingsOnLongPress(pill, category.id);
    }

    // registered once the page's view exists, after the activity's callback: it comes first
    private void registerBack() {
        if (mBackRegistered || mHost.getView() == null) return;
        mBackRegistered = true;
        mHost.requireActivity().getOnBackPressedDispatcher().addCallback(mHost.getViewLifecycleOwner(), mBack);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) mDrawer.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(mDrawer.getWindowToken(), 0);
        mSearch.clearFocus();
    }

    /** @return the categories applied most recently that still exist, most recent first */
    private static List<VideoTagsDb.Category> recentCategories(Context context, List<VideoTagsDb.Category> all) {
        List<VideoTagsDb.Category> recent = new ArrayList<>();
        String saved = PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_RECENT_CATEGORIES, "");
        for (String id : saved.split(",")) {
            if (id.isEmpty()) continue;
            for (VideoTagsDb.Category category : all) {
                if (String.valueOf(category.id).equals(id)) {
                    recent.add(category);
                    break;
                }
            }
        }
        return recent;
    }

    /** Puts the categories applied when the drawer closes at the front of the recent ones, keeping the latest few. */
    private void rememberRecent() {
        if (!mHost.isAdded() || mFilter.getCategoryIds().isEmpty()) return;
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(mHost.requireContext());
        List<Long> ids = new ArrayList<>(mFilter.getCategoryIds());
        for (String id : preferences.getString(PREF_RECENT_CATEGORIES, "").split(",")) {
            if (id.isEmpty()) continue;
            try {
                Long old = Long.valueOf(id);
                if (!ids.contains(old)) ids.add(old);
            } catch (NumberFormatException ignored) {
            }
        }
        if (ids.size() > MAX_RECENT_CATEGORIES) ids = ids.subList(0, MAX_RECENT_CATEGORIES);
        preferences.edit().putString(PREF_RECENT_CATEGORIES, TextUtils.join(",", ids)).apply();
        mRecent = recentCategories(mHost.requireContext(), mAll);
        fillPills();
    }

    /**
     * Shows what the filter keeps under the page's title, or nothing when it is off. The page calls it
     * when it shows and when its filter changes, and clears it with null when it goes.
     */
    public static void showSummary(Fragment page, String summary) {
        if (!(page.getActivity() instanceof AppCompatActivity)) return;
        ActionBar actionBar = ((AppCompatActivity) page.getActivity()).getSupportActionBar();
        if (actionBar != null) actionBar.setSubtitle(summary);
    }
}
