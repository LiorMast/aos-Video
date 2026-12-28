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

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.BaseColumns;
import android.text.TextUtils;
import android.text.format.DateUtils;

import com.archos.mediacenter.video.R;
import com.archos.mediaprovider.video.VideoStore;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * What the filter drawer of a library or folder page keeps (VideoTagsFilterDrawer): only the liked
 * videos, only the videos in every one of some categories, or only the videos in no category. Only
 * library videos can be liked or put in a category (VideoTagsDb), so a file the media library doesn't
 * have never matches an active filter. A library page can also keep only the videos added to the media
 * library between two days, which librarySelection applies and the matcher of the folder pages does not.
 */
public final class VideoTagsFilter {

    private static final String KEY_LIKED_ONLY = "video_tags_filter_liked_only";
    private static final String KEY_UNCATEGORIZED = "video_tags_filter_uncategorized";
    private static final String KEY_CATEGORY_IDS = "video_tags_filter_category_ids";

    private static final String KEY_ADDED_FIRST = "video_tags_filter_added_first";
    private static final String KEY_ADDED_LAST = "video_tags_filter_added_last";

    private boolean mLikedOnly;
    // the library videos in no category, instead of the ones in the chosen categories (none then)
    private boolean mUncategorized;
    private final List<Long> mCategoryIds = new ArrayList<>();
    // the days the videos were added on, both included, or both null for any day
    private LocalDate mAddedFirst;
    private LocalDate mAddedLast;

    public VideoTagsFilter() {
    }

    public VideoTagsFilter(VideoTagsFilter other) {
        mLikedOnly = other.mLikedOnly;
        mUncategorized = other.mUncategorized;
        mCategoryIds.addAll(other.mCategoryIds);
        mAddedFirst = other.mAddedFirst;
        mAddedLast = other.mAddedLast;
    }

    /** @return the filter keeping the videos in that category */
    public static VideoTagsFilter forCategory(long categoryId) {
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.mCategoryIds.add(categoryId);
        return filter;
    }

    public boolean isActive() {
        return usesTags() || mAddedFirst != null;
    }

    private boolean usesTags() {
        return mLikedOnly || usesCategories();
    }

    /** @return true when the categories decide (not only the likes): their file name rules should be applied first */
    public boolean usesCategories() {
        return mUncategorized || !mCategoryIds.isEmpty();
    }

    public boolean isLikedOnly() {
        return mLikedOnly;
    }

    public void setLikedOnly(boolean likedOnly) {
        mLikedOnly = likedOnly;
    }

    public boolean isUncategorized() {
        return mUncategorized;
    }

    /** Showing the videos in no category leaves the chosen categories. */
    public void setUncategorized(boolean uncategorized) {
        mUncategorized = uncategorized;
        if (uncategorized) mCategoryIds.clear();
    }

    /** @return the chosen categories, in the order they were chosen */
    public List<Long> getCategoryIds() {
        return Collections.unmodifiableList(mCategoryIds);
    }

    public boolean hasCategory(long categoryId) {
        return mCategoryIds.contains(categoryId);
    }

    /** Adds the category to the chosen ones or takes it out; choosing one leaves the uncategorized videos. */
    public void toggleCategory(long categoryId) {
        if (mCategoryIds.remove(categoryId)) return;
        mCategoryIds.add(categoryId);
        mUncategorized = false;
    }

    /** Keeps the videos added from the first day to the last one, both included, or with nulls, on any day. */
    public void setAdded(LocalDate first, LocalDate last) {
        mAddedFirst = first;
        mAddedLast = last;
    }

    /** @return the first day the videos were added on, or null for any day */
    public LocalDate getAddedFirst() {
        return mAddedFirst;
    }

    /** @return the last day the videos were added on, or null for any day */
    public LocalDate getAddedLast() {
        return mAddedLast;
    }

    /** @return the days the videos were added on ("Dec 1 – 24, 2026"), or null for any day */
    public String addedLabel(Context context) {
        if (mAddedFirst == null) return null;
        // noon in UTC: the same day whatever the device's time zone
        long noon = 12 * DateUtils.HOUR_IN_MILLIS;
        return DateUtils.formatDateRange(context, mAddedFirst.toEpochDay() * DateUtils.DAY_IN_MILLIS + noon,
                mAddedLast.toEpochDay() * DateUtils.DAY_IN_MILLIS + noon + 1, DateUtils.FORMAT_SHOW_DATE
                        | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_ABBREV_MONTH | DateUtils.FORMAT_UTC);
    }

    public void clear() {
        mLikedOnly = false;
        mUncategorized = false;
        mCategoryIds.clear();
        setAdded(null, null);
    }

    /** Puts the filter in the bundle (the state of a page, or the arguments of the page of a subfolder). */
    public void toBundle(Bundle bundle) {
        bundle.putBoolean(KEY_LIKED_ONLY, mLikedOnly);
        bundle.putBoolean(KEY_UNCATEGORIZED, mUncategorized);
        long[] ids = new long[mCategoryIds.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = mCategoryIds.get(i);
        bundle.putLongArray(KEY_CATEGORY_IDS, ids);
        if (mAddedFirst != null) {
            bundle.putLong(KEY_ADDED_FIRST, mAddedFirst.toEpochDay());
            bundle.putLong(KEY_ADDED_LAST, mAddedLast.toEpochDay());
        } else {
            bundle.remove(KEY_ADDED_FIRST);
            bundle.remove(KEY_ADDED_LAST);
        }
    }

    /** @return the filter of the bundle, or no filter if it has none */
    public static VideoTagsFilter fromBundle(Bundle bundle) {
        VideoTagsFilter filter = new VideoTagsFilter();
        if (bundle == null) return filter;
        filter.mLikedOnly = bundle.getBoolean(KEY_LIKED_ONLY, false);
        filter.mUncategorized = bundle.getBoolean(KEY_UNCATEGORIZED, false);
        long[] ids = bundle.getLongArray(KEY_CATEGORY_IDS);
        if (ids != null) for (long id : ids) if (!filter.mCategoryIds.contains(id)) filter.mCategoryIds.add(id);
        if (bundle.containsKey(KEY_ADDED_FIRST) && bundle.containsKey(KEY_ADDED_LAST))
            filter.setAdded(LocalDate.ofEpochDay(bundle.getLong(KEY_ADDED_FIRST)),
                    LocalDate.ofEpochDay(bundle.getLong(KEY_ADDED_LAST)));
        return filter;
    }

    /**
     * Drops the categories that no longer exist (a category goes with its last video, or is deleted).
     * @return true if one was dropped
     */
    public boolean retainExisting(Context context) {
        List<Long> existing = new ArrayList<>();
        for (VideoTagsDb.Category category : VideoTagsDb.INSTANCE.getAllCategories(context)) existing.add(category.id);
        return mCategoryIds.retainAll(existing);
    }

    /**
     * @return what the filter keeps, for the subtitle of the page ("Added Dec 1 – 24, 2026 · Liked only ·
     * trampling + toilet"), or null if it is off
     */
    public String summary(Context context) {
        if (!isActive()) return null;
        List<String> parts = new ArrayList<>();
        if (mAddedFirst != null) parts.add(context.getString(R.string.video_tags_added_summary, addedLabel(context)));
        if (mLikedOnly) parts.add(context.getString(R.string.video_tags_liked_only));
        if (mUncategorized) {
            parts.add(context.getString(R.string.video_tags_uncategorized));
        } else if (!mCategoryIds.isEmpty()) {
            List<String> names = new ArrayList<>();
            List<VideoTagsDb.Category> all = VideoTagsDb.INSTANCE.getAllCategories(context);
            // in the order they were chosen
            for (long id : mCategoryIds) {
                for (VideoTagsDb.Category category : all) {
                    if (category.id == id) {
                        names.add(category.name);
                        break;
                    }
                }
            }
            // the videos in every one of them
            if (!names.isEmpty()) parts.add(TextUtils.join(" + ", names));
        }
        return TextUtils.join(" · ", parts);
    }

    /** Which paths an active filter keeps, read once from VideoTagsDb. */
    public static final class Matcher {
        // with uncategorized: the paths to leave out; else the paths to keep
        private final Set<String> mPaths;
        // with uncategorized and liked only: the liked paths, among which to keep the uncategorized ones
        private final Set<String> mLiked;
        private final boolean mUncategorized;

        Matcher(Set<String> paths, Set<String> liked, boolean uncategorized) {
            mPaths = paths;
            mLiked = liked;
            mUncategorized = uncategorized;
        }

        /**
         * @param path the video's path as the media library writes it (the _data column)
         * @param indexed false for a file the media library doesn't have, which can have no like nor category
         */
        public boolean matches(String path, boolean indexed) {
            if (!indexed || path == null) return false;
            if (!mUncategorized) return mPaths.contains(path);
            return !mPaths.contains(path) && (mLiked == null || mLiked.contains(path));
        }
    }

    /** @return the paths the filter keeps; reads the database: not on the main thread for a big library */
    public Matcher matcher(Context context) {
        VideoTagsDb db = VideoTagsDb.INSTANCE;
        if (mUncategorized)
            return new Matcher(db.findCategorizedPaths(context),
                    mLikedOnly ? db.findPaths(context, true, Collections.emptyList()) : null, true);
        return new Matcher(db.findPaths(context, mLikedOnly, mCategoryIds), null, false);
    }

    /**
     * @return the condition on the media library's video table keeping the videos of an active filter,
     * to AND with the others of a query; not on the main thread
     */
    public String librarySelection(Context context) {
        List<String> conditions = new ArrayList<>();
        if (mAddedFirst != null) conditions.add(addedSelection(ZoneId.systemDefault()));
        if (usesTags()) conditions.add(tagsSelection(context));
        return TextUtils.join(" AND ", conditions);
    }

    /** @param zone the time zone the days are in */
    String addedSelection(ZoneId zone) {
        String added = VideoStore.MediaColumns.DATE_ADDED; // in seconds
        return added + " >= " + mAddedFirst.atStartOfDay(zone).toEpochSecond()
                + " AND " + added + " < " + mAddedLast.plusDays(1).atStartOfDay(zone).toEpochSecond();
    }

    private String tagsSelection(Context context) {
        VideoTagsDb db = VideoTagsDb.INSTANCE;
        String id = VideoStore.Video.VideoColumns._ID;
        if (!mUncategorized)
            return id + " IN (" + libraryIds(context, db.findPaths(context, mLikedOnly, mCategoryIds)) + ")";
        // the whole library but the videos in a category; with liked only, among the liked ones
        String selection = id + " NOT IN (" + libraryIds(context, db.findCategorizedPaths(context)) + ")";
        if (mLikedOnly)
            selection += " AND " + id + " IN (" + libraryIds(context, db.findPaths(context, true, Collections.emptyList())) + ")";
        return selection;
    }

    /**
     * @return the library ids of the videos at these paths, comma separated, or -1 if none is in the
     * library (an id list keeps the final query short, whatever the number of videos)
     */
    static String libraryIds(Context context, Collection<String> paths) {
        List<String> remaining = new ArrayList<>(paths);
        StringBuilder ids = new StringBuilder();
        for (int start = 0; start < remaining.size(); start += VideoTagsDb.PATHS_PER_QUERY) {
            List<String> chunk = remaining.subList(start, Math.min(remaining.size(), start + VideoTagsDb.PATHS_PER_QUERY));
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
}
