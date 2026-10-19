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

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The videos the user liked and the categories they put them in, keyed by the video's path in the
 * media library (the _data column), so that they survive the video being indexed again.
 *
 * Kept out of media.db on purpose: no media.db schema change, and Nova's export carries this file
 * next to media.db (see MediaLibraryBackupService). A category exists while one video at least is in it.
 */
public enum VideoTagsDb {

    INSTANCE;

    public static final String DATABASE_NAME = "video_tags_db";
    // 2: video_category_exclusions
    private static final int DATABASE_VERSION = 2;

    private static final String LIKES = "likes";
    private static final String CATEGORIES = "categories";
    private static final String VIDEO_CATEGORIES = "video_categories";
    // categories the user took off a video, which the file name rule must not give back
    private static final String EXCLUSIONS = "video_category_exclusions";

    public static final class Category {
        public final long id;
        public final String name;

        Category(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private DatabaseHelper mHelper;

    private synchronized SQLiteDatabase db(Context context) {
        if (mHelper == null) mHelper = new DatabaseHelper(context.getApplicationContext());
        return mHelper.getWritableDatabase();
    }

    /** Closes the database, e.g. before a library import replaces its file. */
    public synchronized void close() {
        if (mHelper != null) {
            mHelper.close();
            mHelper = null;
        }
    }

    public synchronized boolean isLiked(Context context, String path) {
        try (Cursor c = db(context).query(LIKES, new String[]{"path"}, "path = ?", new String[]{path}, null, null, null)) {
            return c.moveToFirst();
        }
    }

    public synchronized void setLiked(Context context, String path, boolean liked) {
        SQLiteDatabase db = db(context);
        if (liked) {
            ContentValues values = new ContentValues();
            values.put("path", path);
            values.put("liked_at", System.currentTimeMillis());
            db.insertWithOnConflict(LIKES, null, values, SQLiteDatabase.CONFLICT_IGNORE);
        } else {
            db.delete(LIKES, "path = ?", new String[]{path});
        }
    }

    // categories (aliased c) with the most videos first, then by name
    private static final String VIDEO_COUNTS = " LEFT JOIN (SELECT category_id, COUNT(*) AS n FROM " + VIDEO_CATEGORIES
            + " GROUP BY category_id) f ON f.category_id = c._id";
    private static final String MOST_VIDEOS_FIRST = " ORDER BY COALESCE(f.n, 0) DESC, c.name";

    /** @return every category, the ones with the most videos first, then by name */
    public synchronized List<Category> getAllCategories(Context context) {
        return categories(db(context).rawQuery(
                "SELECT c._id, c.name FROM " + CATEGORIES + " c" + VIDEO_COUNTS + MOST_VIDEOS_FIRST, null));
    }

    /** @return how many videos each category has, by category id */
    public synchronized Map<Long, Integer> getVideoCounts(Context context) {
        Map<Long, Integer> counts = new java.util.HashMap<>();
        try (Cursor c = db(context).rawQuery("SELECT category_id, COUNT(*) FROM " + VIDEO_CATEGORIES
                + " GROUP BY category_id", null)) {
            while (c.moveToNext()) counts.put(c.getLong(0), c.getInt(1));
        }
        return counts;
    }

    /** Removes the category from every video; the file name rule stops with it. */
    public synchronized void deleteCategory(Context context, long categoryId) {
        SQLiteDatabase db = db(context);
        String[] id = {String.valueOf(categoryId)};
        db.beginTransaction();
        try {
            db.delete(VIDEO_CATEGORIES, "category_id = ?", id);
            db.delete(EXCLUSIONS, "category_id = ?", id);
            db.delete(CATEGORIES, "_id = ?", id);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** @return the categories of the video, the ones with the most videos first, then by name */
    public synchronized List<Category> getCategories(Context context, String path) {
        return categories(db(context).rawQuery(
                "SELECT c._id, c.name FROM " + CATEGORIES + " c JOIN " + VIDEO_CATEGORIES + " vc ON vc.category_id = c._id"
                        + VIDEO_COUNTS + " WHERE vc.path = ?" + MOST_VIDEOS_FIRST, new String[]{path}));
    }

    /**
     * Puts the video in the category of that name, creating the category if needed (names are
     * compared without case, around trimmed spaces).
     * @return the category, or null if the name is blank
     */
    public synchronized Category addToCategory(Context context, String path, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) return null;
        SQLiteDatabase db = db(context);
        db.beginTransaction();
        try {
            ContentValues category = new ContentValues();
            category.put("name", trimmed);
            db.insertWithOnConflict(CATEGORIES, null, category, SQLiteDatabase.CONFLICT_IGNORE);
            Category found;
            try (Cursor c = db.query(CATEGORIES, new String[]{"_id", "name"}, "name = ?", new String[]{trimmed}, null, null, null)) {
                if (!c.moveToFirst()) return null;
                found = new Category(c.getLong(0), c.getString(1));
            }
            ContentValues link = new ContentValues();
            link.put("path", path);
            link.put("category_id", found.id);
            db.insertWithOnConflict(VIDEO_CATEGORIES, null, link, SQLiteDatabase.CONFLICT_IGNORE);
            db.delete(EXCLUSIONS, "path = ? AND category_id = ?", new String[]{path, String.valueOf(found.id)});
            db.setTransactionSuccessful();
            return found;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Takes the video out of the category for good (the file name rule won't put it back), and
     * removes the category if no video is left in it.
     */
    public synchronized void removeFromCategory(Context context, String path, long categoryId) {
        SQLiteDatabase db = db(context);
        String id = String.valueOf(categoryId);
        db.beginTransaction();
        try {
            db.delete(VIDEO_CATEGORIES, "path = ? AND category_id = ?", new String[]{path, id});
            ContentValues exclusion = new ContentValues();
            exclusion.put("path", path);
            exclusion.put("category_id", categoryId);
            db.insertWithOnConflict(EXCLUSIONS, null, exclusion, SQLiteDatabase.CONFLICT_IGNORE);
            int removed = db.delete(CATEGORIES, "_id = ? AND NOT EXISTS (SELECT 1 FROM " + VIDEO_CATEGORIES + " WHERE category_id = ?)",
                    new String[]{id, id});
            if (removed > 0) db.delete(EXCLUSIONS, "category_id = ?", new String[]{id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Puts videos in categories because of their file name, except where the user took the category
     * off the video, and for categories that no longer exist.
     * @return how many videos were added to a category
     */
    public synchronized int addNameMatches(Context context, Map<Long, ? extends Collection<String>> pathsByCategory) {
        if (pathsByCategory.isEmpty()) return 0;
        SQLiteDatabase db = db(context);
        int added = 0;
        db.beginTransaction();
        try (SQLiteStatement insert = db.compileStatement("INSERT OR IGNORE INTO " + VIDEO_CATEGORIES + " (path, category_id)"
                + " SELECT ?1, ?2 WHERE EXISTS (SELECT 1 FROM " + CATEGORIES + " WHERE _id = ?2)"
                + " AND NOT EXISTS (SELECT 1 FROM " + EXCLUSIONS + " WHERE path = ?1 AND category_id = ?2)")) {
            for (Map.Entry<Long, ? extends Collection<String>> entry : pathsByCategory.entrySet()) {
                for (String path : entry.getValue()) {
                    insert.bindString(1, path);
                    insert.bindLong(2, entry.getKey());
                    if (insert.executeInsert() != -1) added++;
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return added;
    }

    /**
     * @param likedOnly only liked videos
     * @param categoryIds videos in any of these categories; empty for no category condition
     * @return the paths of the matching videos. With no condition at all: every video that is liked
     * or in a category.
     */
    public synchronized Set<String> findPaths(Context context, boolean likedOnly, Collection<Long> categoryIds) {
        String sql;
        if (categoryIds.isEmpty()) {
            sql = likedOnly ? "SELECT path FROM " + LIKES
                    : "SELECT path FROM " + LIKES + " UNION SELECT path FROM " + VIDEO_CATEGORIES;
        } else {
            StringBuilder ids = new StringBuilder();
            for (long id : categoryIds) {
                if (ids.length() > 0) ids.append(',');
                ids.append(id);
            }
            sql = "SELECT DISTINCT vc.path FROM " + VIDEO_CATEGORIES + " vc"
                    + (likedOnly ? " JOIN " + LIKES + " l ON l.path = vc.path" : "")
                    + " WHERE vc.category_id IN (" + ids + ")";
        }
        Set<String> paths = new LinkedHashSet<>();
        try (Cursor c = db(context).rawQuery(sql, null)) {
            while (c.moveToNext()) paths.add(c.getString(0));
        }
        return paths;
    }

    private static List<Category> categories(Cursor cursor) {
        List<Category> categories = new ArrayList<>();
        try (Cursor c = cursor) {
            while (c.moveToNext()) categories.add(new Category(c.getLong(0), c.getString(1)));
        }
        return categories;
    }

    private static class DatabaseHelper extends SQLiteOpenHelper {

        DatabaseHelper(Context context) {
            super(context, DATABASE_NAME, null, DATABASE_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + LIKES + " (path TEXT PRIMARY KEY NOT NULL, liked_at INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE " + CATEGORIES + " (_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
            db.execSQL("CREATE TABLE " + VIDEO_CATEGORIES + " (path TEXT NOT NULL, category_id INTEGER NOT NULL,"
                    + " PRIMARY KEY (path, category_id))");
            db.execSQL("CREATE INDEX video_categories_category ON " + VIDEO_CATEGORIES + " (category_id)");
            createExclusions(db);
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 2) createExclusions(db);
        }

        private static void createExclusions(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + EXCLUSIONS + " (path TEXT NOT NULL, category_id INTEGER NOT NULL,"
                    + " PRIMARY KEY (path, category_id))");
        }
    }
}
