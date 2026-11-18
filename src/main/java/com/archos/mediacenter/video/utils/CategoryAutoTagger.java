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

import com.archos.mediaprovider.video.VideoStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Puts library videos in the categories whose name their file name contains, in any form of its
 * words, or one of whose strings it contains anywhere, or one of whose regular expressions it matches
 * (CategoryNameMatcher), unless the file name contains one of the category's except strings, leaving
 * out the videos the user took a category off. Videos added to a category this way also go in the
 * categories it is linked to (VideoTagsDb.addNameMatches); except strings don't stop links.
 */
public final class CategoryAutoTagger {

    private CategoryAutoTagger() {
    }

    /** How many videos got a category and how many lost it after a change of its strings. */
    public static final class Change {
        public final int got;
        public final int lost;

        Change(int got, int lost) {
            this.got = got;
            this.lost = lost;
        }
    }

    /** What gives a category to a video by its file name. */
    private static final class Rule {
        final long categoryId;
        private final String mNameWords;
        private final List<String> mStrings = new ArrayList<>();
        private final List<Pattern> mRegexes = new ArrayList<>();
        private final List<String> mExceptStrings = new ArrayList<>();
        private final List<Pattern> mExceptRegexes = new ArrayList<>();

        Rule(VideoTagsDb.Category category, List<VideoTagsDb.CategoryString> strings) {
            categoryId = category.id;
            mNameWords = CategoryNameMatcher.wordsKey(category.name);
            if (strings != null) {
                for (VideoTagsDb.CategoryString string : strings) {
                    if (string.regex) {
                        Pattern pattern = CategoryNameMatcher.compileRegex(string.text);
                        if (pattern != null) (string.exclude ? mExceptRegexes : mRegexes).add(pattern);
                    } else {
                        String folded = CategoryNameMatcher.fold(string.text);
                        if (!folded.isEmpty()) (string.exclude ? mExceptStrings : mStrings).add(folded);
                    }
                }
            }
        }

        /** The words, the folded name and the name as read of one file, worked out once for every rule. */
        static final class FileName {
            final String words;
            final String folded;
            final String displayed;

            FileName(String path) {
                String name = CategoryNameMatcher.fileName(path);
                words = CategoryNameMatcher.wordsKey(name);
                folded = CategoryNameMatcher.fold(name);
                displayed = CategoryNameMatcher.displayFileName(path);
            }
        }

        boolean matches(FileName file) {
            return gives(file) && !keepsOff(file);
        }

        private boolean gives(FileName file) {
            if (!mNameWords.isEmpty() && file.words.contains(mNameWords)) return true;
            for (String string : mStrings) if (file.folded.contains(string)) return true;
            for (Pattern regex : mRegexes) if (CategoryNameMatcher.regexMatchesName(regex, file.displayed)) return true;
            return false;
        }

        private boolean keepsOff(FileName file) {
            for (String string : mExceptStrings) if (file.folded.contains(string)) return true;
            for (Pattern regex : mExceptRegexes) if (CategoryNameMatcher.regexMatchesName(regex, file.displayed)) return true;
            return false;
        }

        boolean matches(String path) {
            return matches(new FileName(path));
        }
    }

    /** @param onlyCategoryId the rule of that category alone, or null for every category */
    private static List<Rule> rules(Context context, Long onlyCategoryId) {
        Map<Long, List<VideoTagsDb.CategoryString>> strings = VideoTagsDb.INSTANCE.getStrings(context);
        List<Rule> rules = new ArrayList<>();
        for (VideoTagsDb.Category category : VideoTagsDb.INSTANCE.getAllCategories(context)) {
            if (onlyCategoryId == null || onlyCategoryId == category.id)
                rules.add(new Rule(category, strings.get(category.id)));
        }
        return rules;
    }

    private static int sync(Context context, Iterable<String> paths, List<Rule> rules) {
        if (rules.isEmpty()) return 0;
        Map<Long, List<String>> matches = new HashMap<>();
        for (String path : paths) {
            if (path == null) continue;
            // once per file, whatever the number of categories
            Rule.FileName file = new Rule.FileName(path);
            for (Rule rule : rules) {
                if (rule.matches(file)) {
                    List<String> list = matches.get(rule.categoryId);
                    if (list == null) matches.put(rule.categoryId, list = new ArrayList<>());
                    list.add(path);
                }
            }
        }
        return VideoTagsDb.INSTANCE.addNameMatches(context, matches);
    }

    /** @return how many videos were added to a category */
    public static int syncPaths(Context context, Iterable<String> paths) {
        return sync(context, paths, rules(context, null));
    }

    public static int syncVideo(Context context, String path) {
        return syncPaths(context, Collections.singletonList(path));
    }

    /** Goes through the whole library: not on the main thread. */
    public static int syncLibrary(Context context) {
        List<Rule> rules = rules(context, null);
        return rules.isEmpty() ? 0 : sync(context, libraryPaths(context), rules);
    }

    /**
     * Goes through the whole library for that category only, e.g. once a string was attached to it:
     * not on the main thread.
     * @return how many videos got the category
     */
    public static int syncCategory(Context context, long categoryId) {
        return syncCategory(context, categoryId, libraryPaths(context));
    }

    static int syncCategory(Context context, long categoryId, Iterable<String> paths) {
        List<Rule> rules = rules(context, categoryId);
        return rules.isEmpty() ? 0 : sync(context, paths, rules);
    }

    /**
     * Takes the category off the videos a file name rule had put it on and that its rule no longer
     * matches (after a string was detached, or an except string attached). The videos the user put in
     * it keep it; the category goes if no video is left in it.
     * @return how many videos lost the category
     */
    public static int recheckCategory(Context context, long categoryId) {
        List<Rule> rules = rules(context, categoryId);
        if (rules.isEmpty()) return 0; // no such category
        Rule rule = rules.get(0);
        List<String> unmatched = new ArrayList<>();
        for (String path : VideoTagsDb.INSTANCE.getRulePaths(context, categoryId))
            if (!rule.matches(path)) unmatched.add(path);
        return VideoTagsDb.INSTANCE.removeRuleTags(context, categoryId, unmatched);
    }

    /**
     * Attaches the string to the category (VideoTagsDb.addString), then gives the category to the library
     * videos it matches, or for an except string, takes the category off the ones a rule had given it to
     * and it matches. Not on the main thread.
     * @return what changed, or null if the string was not attached
     */
    public static Change attachString(Context context, long categoryId, String string, boolean regex, boolean exclude) {
        return attachString(context, categoryId, string, regex, exclude, null);
    }

    /** @param paths the library's paths, or null to read them when needed */
    static Change attachString(Context context, long categoryId, String string, boolean regex, boolean exclude,
                               Iterable<String> paths) {
        if (!VideoTagsDb.INSTANCE.addString(context, categoryId, string, regex, exclude)) return null;
        if (exclude) return new Change(0, recheckCategory(context, categoryId));
        return new Change(syncCategory(context, categoryId, paths != null ? paths : libraryPaths(context)), 0);
    }

    /**
     * Detaches the string from the category, which then leaves the videos it had come to by a file
     * name rule and that neither its name nor its other strings match any more. The videos the user
     * put in it keep it; the category goes if no video is left in it.
     * @return how many videos lost the category
     */
    public static int removeString(Context context, long categoryId, String string) {
        return detachString(context, categoryId, string, Collections.emptyList()).lost;
    }

    /**
     * Detaches the string as removeString does; for an except string, the library videos it kept the
     * category from then get it if the rule matches them. Not on the main thread.
     */
    public static Change detachString(Context context, long categoryId, String string) {
        return detachString(context, categoryId, string, null);
    }

    /** @param paths the library's paths, or null to read them when needed */
    static Change detachString(Context context, long categoryId, String string, Iterable<String> paths) {
        boolean wasExcept = false;
        List<VideoTagsDb.CategoryString> strings = VideoTagsDb.INSTANCE.getStrings(context).get(categoryId);
        if (strings != null) {
            for (VideoTagsDb.CategoryString attached : strings)
                if (attached.text.equalsIgnoreCase(string) && attached.exclude) wasExcept = true;
        }
        VideoTagsDb.INSTANCE.removeString(context, categoryId, string);
        int lost = recheckCategory(context, categoryId);
        int got = wasExcept ? syncCategory(context, categoryId, paths != null ? paths : libraryPaths(context)) : 0;
        return new Change(got, lost);
    }

    /**
     * Renames the category (VideoTagsDb.renameCategory). Every video in it stays: the ones the old name
     * had given it to are kept as the user's, and the library videos the new name matches get it.
     * Not on the main thread.
     * @return how many videos got the category, or -1 if it was not renamed
     */
    public static int renameCategory(Context context, long categoryId, String name) {
        return renameCategory(context, categoryId, name, null);
    }

    /** @param paths the library's paths, or null to read them */
    static int renameCategory(Context context, long categoryId, String name, Iterable<String> paths) {
        if (!VideoTagsDb.INSTANCE.renameCategory(context, categoryId, name)) return -1;
        List<Rule> rules = rules(context, categoryId);
        if (rules.isEmpty()) return -1;
        Rule rule = rules.get(0);
        List<String> unmatched = new ArrayList<>();
        for (String path : VideoTagsDb.INSTANCE.getRulePaths(context, categoryId))
            if (!rule.matches(path)) unmatched.add(path);
        VideoTagsDb.INSTANCE.keepRuleTags(context, categoryId, unmatched);
        return sync(context, paths != null ? paths : libraryPaths(context), rules);
    }

    private static List<String> libraryPaths(Context context) {
        List<String> paths = new ArrayList<>();
        try (Cursor c = context.getContentResolver().query(VideoStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{VideoStore.MediaColumns.DATA}, null, null, null)) {
            while (c != null && c.moveToNext()) paths.add(c.getString(0));
        }
        return paths;
    }
}
