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
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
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
 * Besides its name, a category can have strings attached (plain, or regular expressions): the videos
 * whose file name contains one get the category, unless it contains one of its except strings
 * (CategoryAutoTagger). A category can be linked to others: a video added to it is added to them too
 * (one way, or both ways as two links).
 *
 * The libraries the user made are here too, so that Nova's export carries them with the rest: a library
 * is a name and locations (see LibraryLocations), and shows the videos of the media library in them.
 */
public enum VideoTagsDb {

    INSTANCE;

    public static final String DATABASE_NAME = "video_tags_db";
    // 2: video_category_exclusions; 3: category_strings and video_categories.by_rule;
    // 4: libraries and library_locations; 5: categories.player;
    // 6: category_links, category_strings.regex and category_strings.exclude
    private static final int DATABASE_VERSION = 6;

    private static final String LIKES = "likes";
    private static final String CATEGORIES = "categories";
    // by_rule is 1 where a file name rule put the video in the category, 0 where the user did (and for
    // the tags made before version 3), 2 (AUTOMATIC) where the automatic suggestions did
    // (recommendations/CategorySuggestions)
    private static final String VIDEO_CATEGORIES = "video_categories";
    private static final int AUTOMATIC = 2;
    // categories the user took off a video, which the file name rule must not give back
    private static final String EXCLUSIONS = "video_category_exclusions";
    // strings attached to a category on the Category settings screen: regex 1 for a regular expression,
    // exclude 1 for an except string (the files containing it don't get the category by a rule)
    private static final String STRINGS = "category_strings";
    // a video added to category from_id is added to to_id too; a two-way link is two rows
    private static final String LINKS = "category_links";
    // the libraries made on the Libraries page, and their locations in the order they were added
    private static final String LIBRARIES = "libraries";
    private static final String LIBRARY_LOCATIONS = "library_locations";

    // SQLite of old Android releases accepts 999 arguments at most
    static final int PATHS_PER_QUERY = 500;

    // the tags read at a time by getCategoryIds, which lets others use the database in between
    static final int TAGS_PER_READ = 2000;

    public static final class Category {
        public final long id;
        public final String name;

        Category(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** A string attached to a category (see CategoryAutoTagger). */
    public static final class CategoryString {
        public final String text;
        // a regular expression, found anywhere in the file name, instead of a plain string
        public final boolean regex;
        // an except string: the files it matches don't get the category by a rule
        public final boolean exclude;

        CategoryString(String text, boolean regex, boolean exclude) {
            this.text = text;
            this.regex = regex;
            this.exclude = exclude;
        }
    }

    /** What some tags were before a change, to take it back. */
    public static final class Undo {
        private static final int NO_TAG = -1;

        private static final class Tag {
            final String path;
            final long categoryId;
            final int byRule;
            final boolean refused;

            Tag(String path, long categoryId, int byRule, boolean refused) {
                this.path = path;
                this.categoryId = categoryId;
                this.byRule = byRule;
                this.refused = refused;
            }
        }

        private final List<Tag> mTags = new ArrayList<>();
    }

    public static final class Library {
        public final long id;
        public final String name;

        Library(long id, String name) {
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
        Map<Long, Integer> counts = new HashMap<>();
        try (Cursor c = db(context).rawQuery("SELECT category_id, COUNT(*) FROM " + VIDEO_CATEGORIES
                + " GROUP BY category_id", null)) {
            while (c.moveToNext()) counts.put(c.getLong(0), c.getInt(1));
        }
        return counts;
    }

    /** @return how many of these videos each category has, by category id, without the categories that have none */
    public synchronized Map<Long, Integer> getVideoCounts(Context context, Collection<String> paths) {
        Map<Long, Integer> counts = new HashMap<>();
        List<String> all = new ArrayList<>(paths);
        for (int start = 0; start < all.size(); start += PATHS_PER_QUERY) {
            List<String> chunk = all.subList(start, Math.min(all.size(), start + PATHS_PER_QUERY));
            try (Cursor c = db(context).rawQuery("SELECT category_id, COUNT(*) FROM " + VIDEO_CATEGORIES + " WHERE path IN ("
                    + TextUtils.join(",", Collections.nCopies(chunk.size(), "?")) + ") GROUP BY category_id",
                    chunk.toArray(new String[0]))) {
                while (c.moveToNext()) {
                    Integer before = counts.get(c.getLong(0));
                    counts.put(c.getLong(0), (before == null ? 0 : before) + c.getInt(1));
                }
            }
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
            db.delete(STRINGS, "category_id = ?", id);
            db.delete(LINKS, "from_id = ?1 OR to_id = ?1", id);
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
     * Reads the tags a part at a time, so that the main thread doesn't wait for all of them. Not on the
     * main thread.
     * @return the ids of the categories of every video that has one, by path
     */
    public Map<String, List<Long>> getCategoryIds(Context context) {
        Map<String, List<Long>> categories = new HashMap<>();
        long last = 0;
        while (last >= 0) last = readCategoryIds(context, last, categories);
        return categories;
    }

    /** @return the row id of the last tag read, or -1 if there are no more after it */
    private synchronized long readCategoryIds(Context context, long after, Map<String, List<Long>> categories) {
        try (Cursor c = db(context).rawQuery("SELECT rowid, path, category_id FROM " + VIDEO_CATEGORIES
                + " WHERE rowid > " + after + " ORDER BY rowid LIMIT " + TAGS_PER_READ, null)) {
            while (c.moveToNext()) {
                after = c.getLong(0);
                categories.computeIfAbsent(c.getString(1), path -> new ArrayList<>()).add(c.getLong(2));
            }
            return c.getCount() < TAGS_PER_READ ? -1 : after;
        }
    }

    /** @return how many tags the videos have, i.e. the categories of each one */
    public synchronized int countTags(Context context) {
        return (int) DatabaseUtils.queryNumEntries(db(context), VIDEO_CATEGORIES);
    }

    /** @return a text that changes when a video gets a category or loses one, or it becomes the user's */
    public synchronized String getTagsState(Context context) {
        try (Cursor c = db(context).rawQuery("SELECT COUNT(*), MAX(rowid), SUM(category_id), SUM(by_rule) FROM "
                + VIDEO_CATEGORIES, null)) {
            c.moveToFirst();
            return c.getLong(0) + " " + c.getLong(1) + " " + c.getLong(2) + " " + c.getLong(3);
        }
    }

    /** @return a text that changes when the user takes a category off a video, or puts it back */
    public synchronized String getRefusedState(Context context) {
        try (Cursor c = db(context).rawQuery("SELECT COUNT(*), MAX(rowid), SUM(category_id) FROM " + EXCLUSIONS, null)) {
            c.moveToFirst();
            return c.getLong(0) + " " + c.getLong(1) + " " + c.getLong(2);
        }
    }

    /**
     * @return the players of the categories of the video that have one (CategoryPlayers: Nova's or an app's
     * package name), in the order of {@link #getCategories}
     */
    public synchronized List<String> getPlayers(Context context, String path) {
        List<String> players = new ArrayList<>();
        try (Cursor c = db(context).rawQuery("SELECT c.player FROM " + CATEGORIES + " c JOIN " + VIDEO_CATEGORIES
                + " vc ON vc.category_id = c._id" + VIDEO_COUNTS + " WHERE vc.path = ? AND c.player IS NOT NULL"
                + MOST_VIDEOS_FIRST, new String[]{path})) {
            while (c.moveToNext()) players.add(c.getString(0));
        }
        return players;
    }

    /** @return the player of the category (CategoryPlayers), or null if it has none */
    public synchronized String getPlayer(Context context, long categoryId) {
        try (Cursor c = db(context).query(CATEGORIES, new String[]{"player"}, "_id = ?",
                new String[]{String.valueOf(categoryId)}, null, null, null)) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }

    /** @param player Nova's, an app's package name, or null for none */
    public synchronized void setPlayer(Context context, long categoryId, String player) {
        ContentValues values = new ContentValues();
        values.put("player", player);
        db(context).update(CATEGORIES, values, "_id = ?", new String[]{String.valueOf(categoryId)});
    }

    /** Puts one video in the category, see the other addToCategory. */
    public synchronized Category addToCategory(Context context, String path, String name) {
        return addToCategory(context, Collections.singletonList(path), name);
    }

    /**
     * Puts the videos in the category of that name, creating the category if needed (names are
     * compared without case, around trimmed spaces), and in the categories it is linked to, following
     * the links on (even the ones the user had taken off the videos: adding one adds the others).
     * @return the category, or null if the name is blank or there is no video
     */
    public synchronized Category addToCategory(Context context, Collection<String> paths, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || paths.isEmpty()) return null;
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
            Set<Long> given = linkedFrom(links(db), found.id);
            given.add(found.id);
            tag(db, paths, given);
            db.setTransactionSuccessful();
            return found;
        } finally {
            db.endTransaction();
        }
    }

    /** Puts the videos in the categories as the user's choice, even where something else had put them already. */
    private static void tag(SQLiteDatabase db, Collection<String> paths, Set<Long> categoryIds) {
        try (SQLiteStatement tag = db.compileStatement("INSERT OR REPLACE INTO " + VIDEO_CATEGORIES
                + " (path, category_id, by_rule) VALUES (?, ?, 0)");
             SQLiteStatement forgetExclusion = db.compileStatement("DELETE FROM " + EXCLUSIONS
                     + " WHERE path = ? AND category_id = ?")) {
            for (String path : paths) {
                for (long id : categoryIds) {
                    tag.bindString(1, path);
                    tag.bindLong(2, id);
                    tag.executeInsert();
                    forgetExclusion.bindString(1, path);
                    forgetExclusion.bindLong(2, id);
                    forgetExclusion.executeUpdateDelete();
                }
            }
        }
    }

    /**
     * Puts the videos in the category and the ones it is linked to, like addToCategory.
     * @return what takes it back, or null if the category no longer exists
     */
    public synchronized Undo give(Context context, Collection<String> paths, long categoryId) {
        SQLiteDatabase db = db(context);
        db.beginTransaction();
        try {
            if (!exists(db, categoryId)) return null;
            Set<Long> given = linkedFrom(links(db), categoryId);
            given.add(categoryId);
            Undo undo = new Undo();
            for (String path : paths) remember(db, path, given, undo);
            tag(db, paths, given);
            db.setTransactionSuccessful();
            return undo;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Remembers that the videos are not of these categories, as if the user had taken them off: neither a
     * file name rule nor the automatic suggestions give them. A category the video is in stays.
     * @param categoryIds by path
     * @return what takes it back
     */
    public synchronized Undo refuse(Context context, Map<String, ? extends Collection<Long>> categoryIds) {
        SQLiteDatabase db = db(context);
        Undo undo = new Undo();
        db.beginTransaction();
        try (SQLiteStatement refuse = db.compileStatement("INSERT OR IGNORE INTO " + EXCLUSIONS + " (path, category_id)"
                + " SELECT ?1, ?2 WHERE NOT EXISTS (SELECT 1 FROM " + VIDEO_CATEGORIES + " WHERE path = ?1 AND category_id = ?2)")) {
            for (Map.Entry<String, ? extends Collection<Long>> video : categoryIds.entrySet()) {
                remember(db, video.getKey(), video.getValue(), undo);
                for (long id : video.getValue()) {
                    refuse.bindString(1, video.getKey());
                    refuse.bindLong(2, id);
                    refuse.executeInsert();
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return undo;
    }

    private static boolean exists(SQLiteDatabase db, long categoryId) {
        return DatabaseUtils.queryNumEntries(db, CATEGORIES, "_id = ?", new String[]{String.valueOf(categoryId)}) > 0;
    }

    private static void remember(SQLiteDatabase db, String path, Collection<Long> categoryIds, Undo undo) {
        Map<Long, Integer> tags = new HashMap<>();
        Set<Long> refused = new LinkedHashSet<>();
        try (Cursor c = db.query(VIDEO_CATEGORIES, new String[]{"category_id", "by_rule"}, "path = ?", new String[]{path},
                null, null, null)) {
            while (c.moveToNext()) tags.put(c.getLong(0), c.getInt(1));
        }
        try (Cursor c = db.query(EXCLUSIONS, new String[]{"category_id"}, "path = ?", new String[]{path}, null, null, null)) {
            while (c.moveToNext()) refused.add(c.getLong(0));
        }
        for (long id : categoryIds)
            undo.mTags.add(new Undo.Tag(path, id, tags.getOrDefault(id, Undo.NO_TAG), refused.contains(id)));
    }

    /** Takes back what give, refuse, keepAutomatic or removeAutomatic did, leaving alone whatever else changed since. */
    public synchronized void undo(Context context, Undo undo) {
        SQLiteDatabase db = db(context);
        db.beginTransaction();
        try {
            Set<Long> emptied = new LinkedHashSet<>();
            for (Undo.Tag tag : undo.mTags) {
                String[] key = {tag.path, String.valueOf(tag.categoryId)};
                db.delete(VIDEO_CATEGORIES, "path = ? AND category_id = ?", key);
                db.delete(EXCLUSIONS, "path = ? AND category_id = ?", key);
                if (!exists(db, tag.categoryId)) continue; // deleted since
                ContentValues values = new ContentValues();
                values.put("path", tag.path);
                values.put("category_id", tag.categoryId);
                if (tag.refused) db.insert(EXCLUSIONS, null, values);
                if (tag.byRule == Undo.NO_TAG) {
                    emptied.add(tag.categoryId);
                } else {
                    values.put("by_rule", tag.byRule);
                    db.insert(VIDEO_CATEGORIES, null, values);
                }
            }
            for (long id : emptied) deleteIfEmpty(db, String.valueOf(id));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** @return the categories the user took off each video, by path */
    public synchronized Map<String, Set<Long>> getRefused(Context context) {
        Map<String, Set<Long>> refused = new HashMap<>();
        try (Cursor c = db(context).query(EXCLUSIONS, new String[]{"path", "category_id"}, null, null, null, null, null)) {
            while (c.moveToNext()) refused.computeIfAbsent(c.getString(0), path -> new LinkedHashSet<>()).add(c.getLong(1));
        }
        return refused;
    }

    /**
     * Puts videos in a category because of the automatic suggestions, and in the ones it is linked to, except
     * the videos that are in a category already and the ones the user took it off.
     * @return how many videos were added to a category
     */
    public synchronized int addAutomatic(Context context, Map<String, Long> categoryIds) {
        SQLiteDatabase db = db(context);
        int added = 0;
        db.beginTransaction();
        try (SQLiteStatement insert = db.compileStatement("INSERT INTO " + VIDEO_CATEGORIES + " (path, category_id, by_rule)"
                + " SELECT ?1, ?2, " + AUTOMATIC + " WHERE EXISTS (SELECT 1 FROM " + CATEGORIES + " WHERE _id = ?2)"
                + " AND NOT EXISTS (SELECT 1 FROM " + VIDEO_CATEGORIES + " WHERE path = ?1)"
                + " AND NOT EXISTS (SELECT 1 FROM " + EXCLUSIONS + " WHERE path = ?1 AND category_id = ?2)")) {
            for (Map.Entry<String, Long> video : categoryIds.entrySet()) {
                insert.bindString(1, video.getKey());
                insert.bindLong(2, video.getValue());
                if (insert.executeInsert() != -1) added++;
            }
            applyLinks(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return added;
    }

    /** @return the categories the automatic suggestions gave and the user didn't check yet, by path */
    public synchronized Map<String, List<Long>> getAutomatic(Context context) {
        Map<String, List<Long>> automatic = new HashMap<>();
        try (Cursor c = db(context).query(VIDEO_CATEGORIES, new String[]{"path", "category_id"}, "by_rule = " + AUTOMATIC,
                null, null, null, null)) {
            while (c.moveToNext()) automatic.computeIfAbsent(c.getString(0), path -> new ArrayList<>()).add(c.getLong(1));
        }
        return automatic;
    }

    /** @return what the automatic categories of these videos are before something is done with them */
    private Undo rememberAutomatic(Context context, Collection<String> paths) {
        Map<String, List<Long>> automatic = getAutomatic(context);
        Undo undo = new Undo();
        for (String path : paths) remember(db(context), path, automatic.getOrDefault(path, Collections.emptyList()), undo);
        return undo;
    }

    /**
     * Makes the automatic categories of these videos the user's.
     * @return what takes it back
     */
    public synchronized Undo keepAutomatic(Context context, Collection<String> paths) {
        SQLiteDatabase db = db(context);
        Undo undo = rememberAutomatic(context, paths);
        ContentValues kept = new ContentValues();
        kept.put("by_rule", 0);
        db.beginTransaction();
        try {
            for (String path : paths)
                db.update(VIDEO_CATEGORIES, kept, "path = ? AND by_rule = " + AUTOMATIC, new String[]{path});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return undo;
    }

    /**
     * Takes these videos out of their automatic categories for good, like removeFromCategory.
     * @return what takes it back
     */
    public synchronized Undo removeAutomatic(Context context, Collection<String> paths) {
        Undo undo = rememberAutomatic(context, paths);
        Map<Long, List<String>> byCategory = new HashMap<>();
        for (Undo.Tag tag : undo.mTags)
            byCategory.computeIfAbsent(tag.categoryId, category -> new ArrayList<>()).add(tag.path);
        for (Map.Entry<Long, List<String>> category : byCategory.entrySet())
            removeFromCategory(context, category.getValue(), category.getKey());
        return undo;
    }

    /** Takes one video out of the category, see the other removeFromCategory. */
    public synchronized void removeFromCategory(Context context, String path, long categoryId) {
        removeFromCategory(context, Collections.singletonList(path), categoryId);
    }

    /**
     * Takes the videos out of the category for good (the file name rule won't put them back), and
     * removes the category if no video is left in it.
     */
    public synchronized void removeFromCategory(Context context, Collection<String> paths, long categoryId) {
        SQLiteDatabase db = db(context);
        db.beginTransaction();
        try (SQLiteStatement untag = db.compileStatement("DELETE FROM " + VIDEO_CATEGORIES
                + " WHERE path = ? AND category_id = ?");
             SQLiteStatement exclude = db.compileStatement("INSERT OR IGNORE INTO " + EXCLUSIONS
                     + " (path, category_id) VALUES (?, ?)")) {
            for (String path : paths) {
                untag.bindString(1, path);
                untag.bindLong(2, categoryId);
                untag.executeUpdateDelete();
                exclude.bindString(1, path);
                exclude.bindLong(2, categoryId);
                exclude.executeInsert();
            }
            deleteIfEmpty(db, String.valueOf(categoryId));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // a category exists while one video at least is in it
    private static void deleteIfEmpty(SQLiteDatabase db, String id) {
        int removed = db.delete(CATEGORIES, "_id = ? AND NOT EXISTS (SELECT 1 FROM " + VIDEO_CATEGORIES + " WHERE category_id = ?)",
                new String[]{id, id});
        if (removed == 0) return;
        db.delete(EXCLUSIONS, "category_id = ?", new String[]{id});
        db.delete(STRINGS, "category_id = ?", new String[]{id});
        db.delete(LINKS, "from_id = ?1 OR to_id = ?1", new String[]{id});
    }

    /**
     * Puts videos in categories because of their file name (the category's name or one of its
     * strings), except where the user took the category off the video, and for categories that no
     * longer exist. The categories they are in then give the videos the categories they are linked to
     * (see applyLinks).
     * @return how many videos were added to a category by their file name (not counting the links)
     */
    public synchronized int addNameMatches(Context context, Map<Long, ? extends Collection<String>> pathsByCategory) {
        if (pathsByCategory.isEmpty()) return 0;
        SQLiteDatabase db = db(context);
        int added = 0;
        db.beginTransaction();
        try (SQLiteStatement insert = db.compileStatement("INSERT OR IGNORE INTO " + VIDEO_CATEGORIES + " (path, category_id, by_rule)"
                + " SELECT ?1, ?2, 1 WHERE EXISTS (SELECT 1 FROM " + CATEGORIES + " WHERE _id = ?2)"
                + " AND NOT EXISTS (SELECT 1 FROM " + EXCLUSIONS + " WHERE path = ?1 AND category_id = ?2)")) {
            for (Map.Entry<Long, ? extends Collection<String>> entry : pathsByCategory.entrySet()) {
                for (String path : entry.getValue()) {
                    insert.bindString(1, path);
                    insert.bindLong(2, entry.getKey());
                    if (insert.executeInsert() != -1) added++;
                }
            }
            applyLinks(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return added;
    }

    /**
     * @return the strings attached to each category, by category id: the ones that give the category
     * first, then the except strings, each in alphabetical order
     */
    public synchronized Map<Long, List<CategoryString>> getStrings(Context context) {
        Map<Long, List<CategoryString>> strings = new HashMap<>();
        try (Cursor c = db(context).query(STRINGS, new String[]{"category_id", "string", "regex", "exclude"},
                null, null, null, null, "exclude, string")) {
            while (c.moveToNext()) {
                List<CategoryString> list = strings.get(c.getLong(0));
                if (list == null) strings.put(c.getLong(0), list = new ArrayList<>());
                list.add(new CategoryString(c.getString(1), c.getInt(2) != 0, c.getInt(3) != 0));
            }
        }
        return strings;
    }

    /** Attaches a plain string that gives the category, see the other addString. */
    public synchronized boolean addString(Context context, long categoryId, String string) {
        return addString(context, categoryId, string, false, false);
    }

    /**
     * Attaches a string, trimmed, to the category; CategoryAutoTagger then gives the category to the
     * videos whose file name contains it, or with exclude, keeps it from the ones whose file name does.
     * @param regex a regular expression (CategoryNameMatcher.compileRegex), never folded
     * @return false if the category no longer exists, the string is blank, an invalid regular
     * expression, or already attached (plain strings that CategoryNameMatcher.fold makes equal are the
     * same, and a text is attached once, whether it gives or keeps the category off)
     */
    public synchronized boolean addString(Context context, long categoryId, String string, boolean regex, boolean exclude) {
        String trimmed = string == null ? "" : string.trim();
        String folded = CategoryNameMatcher.fold(trimmed);
        if (regex ? CategoryNameMatcher.compileRegex(trimmed) == null : folded.isEmpty()) return false;
        SQLiteDatabase db = db(context);
        String id = String.valueOf(categoryId);
        db.beginTransaction();
        try {
            if (DatabaseUtils.queryNumEntries(db, CATEGORIES, "_id = ?", new String[]{id}) == 0) return false;
            if (!regex) {
                try (Cursor c = db.query(STRINGS, new String[]{"string"}, "category_id = ? AND regex = 0",
                        new String[]{id}, null, null, null)) {
                    while (c.moveToNext()) if (CategoryNameMatcher.fold(c.getString(0)).equals(folded)) return false;
                }
            }
            ContentValues values = new ContentValues();
            values.put("category_id", categoryId);
            values.put("string", trimmed);
            values.put("regex", regex ? 1 : 0);
            values.put("exclude", exclude ? 1 : 0);
            // the primary key refuses a text already attached, without case
            boolean added = db.insertWithOnConflict(STRINGS, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1;
            db.setTransactionSuccessful();
            return added;
        } finally {
            db.endTransaction();
        }
    }

    /** Detaches the string from the category; see CategoryAutoTagger.removeString for its videos. */
    public synchronized void removeString(Context context, long categoryId, String string) {
        db(context).delete(STRINGS, "category_id = ? AND string = ?", new String[]{String.valueOf(categoryId), string});
    }

    /** @return the paths of the videos a file name rule put in the category, not the user */
    public synchronized List<String> getRulePaths(Context context, long categoryId) {
        List<String> paths = new ArrayList<>();
        try (Cursor c = db(context).query(VIDEO_CATEGORIES, new String[]{"path"}, "category_id = ? AND by_rule = 1",
                new String[]{String.valueOf(categoryId)}, null, null, null)) {
            while (c.moveToNext()) paths.add(c.getString(0));
        }
        return paths;
    }

    /**
     * Takes the category off these videos where a file name rule had put it, without remembering it
     * as the user's choice (unlike removeFromCategory), and removes the category if no video is left
     * in it.
     * @return how many videos lost the category
     */
    public synchronized int removeRuleTags(Context context, long categoryId, Collection<String> paths) {
        if (paths.isEmpty()) return 0;
        SQLiteDatabase db = db(context);
        String id = String.valueOf(categoryId);
        int removed = 0;
        db.beginTransaction();
        try {
            for (String path : paths)
                removed += db.delete(VIDEO_CATEGORIES, "path = ? AND category_id = ? AND by_rule = 1", new String[]{path, id});
            deleteIfEmpty(db, id);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return removed;
    }

    /**
     * Makes these tags of the category the user's, as if they had ticked it: a file name rule no longer
     * takes them back (see removeRuleTags).
     */
    public synchronized void keepRuleTags(Context context, long categoryId, Collection<String> paths) {
        if (paths.isEmpty()) return;
        SQLiteDatabase db = db(context);
        String id = String.valueOf(categoryId);
        ContentValues kept = new ContentValues();
        kept.put("by_rule", 0);
        db.beginTransaction();
        try {
            for (String path : paths)
                db.update(VIDEO_CATEGORIES, kept, "path = ? AND category_id = ? AND by_rule = 1", new String[]{path, id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Renames the category (trimmed). Its videos, strings, links and player stay, as they go by its id.
     * @return false if the name is blank, another category has it, or the category no longer exists
     */
    public synchronized boolean renameCategory(Context context, long categoryId, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) return false;
        ContentValues category = new ContentValues();
        category.put("name", trimmed);
        try {
            return db(context).update(CATEGORIES, category, "_id = ?", new String[]{String.valueOf(categoryId)}) == 1;
        } catch (SQLiteConstraintException e) {
            return false; // the name of another category
        }
    }

    /** @return the categories each category is linked to (a video added to it is added to them), by category id */
    public synchronized Map<Long, Set<Long>> getLinks(Context context) {
        return links(db(context));
    }

    private static Map<Long, Set<Long>> links(SQLiteDatabase db) {
        Map<Long, Set<Long>> links = new HashMap<>();
        // links to categories that exist, in the order they were made
        try (Cursor c = db.rawQuery("SELECT from_id, to_id FROM " + LINKS + " WHERE from_id IN (SELECT _id FROM "
                + CATEGORIES + ") AND to_id IN (SELECT _id FROM " + CATEGORIES + ") ORDER BY rowid", null)) {
            while (c.moveToNext()) {
                Set<Long> to = links.get(c.getLong(0));
                if (to == null) links.put(c.getLong(0), to = new LinkedHashSet<>());
                to.add(c.getLong(1));
            }
        }
        return links;
    }

    /**
     * @param links from getLinks
     * @return the categories a video added to that category goes in too, following the links on, without it
     */
    public static Set<Long> linkedFrom(Map<Long, Set<Long>> links, long categoryId) {
        Set<Long> reached = new LinkedHashSet<>();
        List<Long> next = new ArrayList<>();
        next.add(categoryId);
        while (!next.isEmpty()) {
            Set<Long> to = links.get(next.remove(0));
            if (to == null) continue;
            for (long id : to) if (id != categoryId && reached.add(id)) next.add(id);
        }
        return reached;
    }

    /**
     * Links the categories: a video added to the first one is added to the second one, and the other way
     * round with twoWay. The videos already in them get the linked category at once (applyLinks).
     * @return how many videos were added to a category, or -1 if the two are one category or one no
     * longer exists
     */
    public synchronized int link(Context context, long fromId, long toId, boolean twoWay) {
        if (fromId == toId) return -1;
        SQLiteDatabase db = db(context);
        db.beginTransaction();
        try {
            if (DatabaseUtils.queryNumEntries(db, CATEGORIES, "_id = ? OR _id = ?",
                    new String[]{String.valueOf(fromId), String.valueOf(toId)}) != 2) return -1;
            insertLink(db, fromId, toId);
            if (twoWay) insertLink(db, toId, fromId);
            int added = applyLinks(db);
            db.setTransactionSuccessful();
            return added;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Makes the link between the categories go both ways, or from the first one only.
     * @return how many videos were added to a category (only when it becomes two-way)
     */
    public synchronized int setTwoWay(Context context, long fromId, long toId, boolean twoWay) {
        SQLiteDatabase db = db(context);
        db.beginTransaction();
        try {
            int added = 0;
            if (!twoWay) {
                db.delete(LINKS, "from_id = ? AND to_id = ?", new String[]{String.valueOf(toId), String.valueOf(fromId)});
            } else if (DatabaseUtils.queryNumEntries(db, LINKS, "from_id = ? AND to_id = ?",
                    new String[]{String.valueOf(fromId), String.valueOf(toId)}) > 0) {
                insertLink(db, toId, fromId);
                added = applyLinks(db);
            }
            db.setTransactionSuccessful();
            return added;
        } finally {
            db.endTransaction();
        }
    }

    /** Removes the link between the categories, both ways. Their videos stay in them. */
    public synchronized void unlink(Context context, long categoryId, long otherId) {
        db(context).delete(LINKS, "(from_id = ?1 AND to_id = ?2) OR (from_id = ?2 AND to_id = ?1)",
                new String[]{String.valueOf(categoryId), String.valueOf(otherId)});
    }

    private static void insertLink(SQLiteDatabase db, long fromId, long toId) {
        ContentValues link = new ContentValues();
        link.put("from_id", fromId);
        link.put("to_id", toId);
        db.insertWithOnConflict(LINKS, null, link, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /**
     * Gives every video the categories that the ones it is in are linked to, following the links on,
     * except where the user took the category off the video. These tags count as the user's (by_rule 0),
     * also where a file name rule had put the category already: removing a string doesn't take them back.
     * The ones that only come from an automatic category are automatic too.
     * @return how many videos were added to a category
     */
    private static int applyLinks(SQLiteDatabase db) {
        if (DatabaseUtils.queryNumEntries(db, LINKS) == 0) return 0;
        long before = DatabaseUtils.queryNumEntries(db, VIDEO_CATEGORIES);
        long count = before;
        while (true) {
            // one link further on each time, until no video gets a category
            db.execSQL("INSERT OR IGNORE INTO " + VIDEO_CATEGORIES + " (path, category_id, by_rule)"
                    + " SELECT vc.path, l.to_id, MIN(CASE vc.by_rule WHEN " + AUTOMATIC + " THEN " + AUTOMATIC + " ELSE 0 END)"
                    + " FROM " + VIDEO_CATEGORIES + " vc JOIN " + LINKS + " l ON l.from_id = vc.category_id"
                    + " WHERE EXISTS (SELECT 1 FROM " + CATEGORIES + " WHERE _id = l.to_id)"
                    + " AND NOT EXISTS (SELECT 1 FROM " + EXCLUSIONS + " e WHERE e.path = vc.path AND e.category_id = l.to_id)"
                    + " GROUP BY vc.path, l.to_id");
            long now = DatabaseUtils.queryNumEntries(db, VIDEO_CATEGORIES);
            if (now == count) break;
            count = now;
        }
        // a category a file name rule had put on a video also comes from a link: the rule no longer takes it back
        db.execSQL("UPDATE " + VIDEO_CATEGORIES + " SET by_rule = 0 WHERE by_rule = 1 AND EXISTS (SELECT 1 FROM "
                + VIDEO_CATEGORIES + " s JOIN " + LINKS + " l ON l.from_id = s.category_id AND s.by_rule != " + AUTOMATIC
                + " WHERE s.path = " + VIDEO_CATEGORIES + ".path AND l.to_id = " + VIDEO_CATEGORIES + ".category_id)");
        return (int) (count - before);
    }

    /**
     * @param likedOnly only liked videos
     * @param categoryIds videos in every one of these categories; empty for no category condition
     * @return the paths of the matching videos. With no condition at all: every video that is liked
     * or in a category.
     */
    public synchronized Set<String> findPaths(Context context, boolean likedOnly, Collection<Long> categoryIds) {
        String sql;
        if (categoryIds.isEmpty()) {
            sql = likedOnly ? "SELECT path FROM " + LIKES
                    : "SELECT path FROM " + LIKES + " UNION SELECT path FROM " + VIDEO_CATEGORIES;
        } else {
            Set<Long> distinct = new LinkedHashSet<>(categoryIds);
            StringBuilder ids = new StringBuilder();
            for (long id : distinct) {
                if (ids.length() > 0) ids.append(',');
                ids.append(id);
            }
            sql = "SELECT vc.path FROM " + VIDEO_CATEGORIES + " vc"
                    + (likedOnly ? " JOIN " + LIKES + " l ON l.path = vc.path" : "")
                    + " WHERE vc.category_id IN (" + ids + ") GROUP BY vc.path"
                    + " HAVING COUNT(DISTINCT vc.category_id) = " + distinct.size();
        }
        Set<String> paths = new LinkedHashSet<>();
        try (Cursor c = db(context).rawQuery(sql, null)) {
            while (c.moveToNext()) paths.add(c.getString(0));
        }
        return paths;
    }

    /** @return the paths of the videos that are in that category, and of the ones the user took off it or refused for it */
    public synchronized Set<String> findDecidedPaths(Context context, long categoryId) {
        Set<String> paths = new HashSet<>();
        String id = String.valueOf(categoryId);
        try (Cursor c = db(context).rawQuery("SELECT path FROM " + VIDEO_CATEGORIES + " WHERE category_id = ? UNION ALL"
                + " SELECT path FROM " + EXCLUSIONS + " WHERE category_id = ?", new String[]{id, id})) {
            while (c.moveToNext()) paths.add(c.getString(0));
        }
        return paths;
    }

    /** @return the paths of the videos that are in a category at least */
    public synchronized Set<String> findCategorizedPaths(Context context) {
        Set<String> paths = new LinkedHashSet<>();
        try (Cursor c = db(context).rawQuery("SELECT DISTINCT path FROM " + VIDEO_CATEGORIES, null)) {
            while (c.moveToNext()) paths.add(c.getString(0));
        }
        return paths;
    }

    /** @return every library, by name */
    public synchronized List<Library> getLibraries(Context context) {
        List<Library> libraries = new ArrayList<>();
        try (Cursor c = db(context).query(LIBRARIES, new String[]{"_id", "name"}, null, null, null, null, "name")) {
            while (c.moveToNext()) libraries.add(new Library(c.getLong(0), c.getString(1)));
        }
        return libraries;
    }

    /** @return the library, or null if there is none with that id */
    public synchronized Library getLibrary(Context context, long libraryId) {
        try (Cursor c = db(context).query(LIBRARIES, new String[]{"_id", "name"}, "_id = ?",
                new String[]{String.valueOf(libraryId)}, null, null, null)) {
            return c.moveToFirst() ? new Library(c.getLong(0), c.getString(1)) : null;
        }
    }

    /**
     * Makes a library of that name (names are compared without case, around trimmed spaces).
     * @return the library, or null if the name is blank or a library has it already
     */
    public synchronized Library createLibrary(Context context, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) return null;
        ContentValues library = new ContentValues();
        library.put("name", trimmed);
        long id = db(context).insertWithOnConflict(LIBRARIES, null, library, SQLiteDatabase.CONFLICT_IGNORE);
        return id == -1 ? null : new Library(id, trimmed);
    }

    /** @return false if the name is blank, another library has it, or the library no longer exists */
    public synchronized boolean renameLibrary(Context context, long libraryId, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) return false;
        ContentValues library = new ContentValues();
        library.put("name", trimmed);
        try {
            return db(context).update(LIBRARIES, library, "_id = ?", new String[]{String.valueOf(libraryId)}) == 1;
        } catch (SQLiteConstraintException e) {
            return false; // the name of another library
        }
    }

    /** Deletes the library with its locations. The videos are left alone: they are not the library's. */
    public synchronized void deleteLibrary(Context context, long libraryId) {
        SQLiteDatabase db = db(context);
        String[] id = {String.valueOf(libraryId)};
        db.beginTransaction();
        try {
            db.delete(LIBRARY_LOCATIONS, "library_id = ?", id);
            db.delete(LIBRARIES, "_id = ?", id);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** @return the locations of the library (LibraryLocations.normalize), in the order they were added */
    public synchronized List<String> getLocations(Context context, long libraryId) {
        List<String> locations = new ArrayList<>();
        try (Cursor c = db(context).query(LIBRARY_LOCATIONS, new String[]{"location"}, "library_id = ?",
                new String[]{String.valueOf(libraryId)}, null, null, "rowid")) {
            while (c.moveToNext()) locations.add(c.getString(0));
        }
        return locations;
    }

    /** @return how many locations each library has, by library id (a library without one is absent) */
    public synchronized Map<Long, Integer> getLocationCounts(Context context) {
        Map<Long, Integer> counts = new HashMap<>();
        try (Cursor c = db(context).rawQuery("SELECT library_id, COUNT(*) FROM " + LIBRARY_LOCATIONS
                + " GROUP BY library_id", null)) {
            while (c.moveToNext()) counts.put(c.getLong(0), c.getInt(1));
        }
        return counts;
    }

    /**
     * Adds a location to the library, as LibraryLocations.normalize writes it.
     * @return false if the library no longer exists, the location is blank, or the library has it already
     */
    public synchronized boolean addLocation(Context context, long libraryId, String location) {
        String normalized = LibraryLocations.normalize(location);
        if (normalized.isEmpty()) return false;
        SQLiteDatabase db = db(context);
        String id = String.valueOf(libraryId);
        db.beginTransaction();
        try {
            if (DatabaseUtils.queryNumEntries(db, LIBRARIES, "_id = ?", new String[]{id}) == 0) return false;
            ContentValues row = new ContentValues();
            row.put("library_id", libraryId);
            row.put("location", normalized);
            boolean added = db.insertWithOnConflict(LIBRARY_LOCATIONS, null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1;
            db.setTransactionSuccessful();
            return added;
        } finally {
            db.endTransaction();
        }
    }

    /** Takes the location (as it was returned by getLocations) out of the library. */
    public synchronized void removeLocation(Context context, long libraryId, String location) {
        db(context).delete(LIBRARY_LOCATIONS, "library_id = ? AND location = ?",
                new String[]{String.valueOf(libraryId), location});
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
            upgradeTo3(db);
            upgradeTo4(db);
            upgradeTo5(db);
            upgradeTo6(db);
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 2) createExclusions(db);
            if (oldVersion < 3) upgradeTo3(db);
            if (oldVersion < 4) upgradeTo4(db);
            if (oldVersion < 5) upgradeTo5(db);
            if (oldVersion < 6) upgradeTo6(db);
        }

        // links between categories, and regular expressions and except strings among the strings
        private static void upgradeTo6(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + LINKS + " (from_id INTEGER NOT NULL, to_id INTEGER NOT NULL,"
                    + " PRIMARY KEY (from_id, to_id))");
            db.execSQL("ALTER TABLE " + STRINGS + " ADD COLUMN regex INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE " + STRINGS + " ADD COLUMN exclude INTEGER NOT NULL DEFAULT 0");
        }

        // the player a category opens its videos with: Nova's, an app's package name, or null for the setting's
        private static void upgradeTo5(SQLiteDatabase db) {
            db.execSQL("ALTER TABLE " + CATEGORIES + " ADD COLUMN player TEXT");
        }

        // the libraries, and the locations whose videos they show
        private static void upgradeTo4(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + LIBRARIES + " (_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
            db.execSQL("CREATE TABLE IF NOT EXISTS " + LIBRARY_LOCATIONS + " (library_id INTEGER NOT NULL,"
                    + " location TEXT NOT NULL, PRIMARY KEY (library_id, location))");
        }

        private static void createExclusions(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + EXCLUSIONS + " (path TEXT NOT NULL, category_id INTEGER NOT NULL,"
                    + " PRIMARY KEY (path, category_id))");
        }

        // the strings attached to categories, and which tags a file name rule made (older ones count as the user's)
        private static void upgradeTo3(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + STRINGS + " (category_id INTEGER NOT NULL,"
                    + " string TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (category_id, string))");
            db.execSQL("ALTER TABLE " + VIDEO_CATEGORIES + " ADD COLUMN by_rule INTEGER NOT NULL DEFAULT 0");
        }
    }
}
