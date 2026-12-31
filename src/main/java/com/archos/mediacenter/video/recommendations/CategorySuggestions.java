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
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.widget.Toast;

import androidx.annotation.StringRes;
import androidx.preference.PreferenceManager;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.utils.CategoryAutoTagger;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediaprovider.video.VideoStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The categories that library videos may belong to, from the ones of the videos most like them: links
 * between the videos (VideoLikeness, SavedLinks), along which the known categories spread (LabelSpreading).
 * How well that works is in doc/CATEGORY_SUGGESTIONS.md. The first time takes a minute or so, then what
 * takes long is kept in files and the rest in memory. Nothing is done until something is asked for.
 */
public final class CategorySuggestions {

    private static final Logger log = LoggerFactory.getLogger(CategorySuggestions.class);

    private static final int LINKS = 15;
    private static final int MAX_SUGGESTIONS = 3;
    // how sure a suggestion is at least, and the same for a video with many categories: the more it has, the
    // less sure any other one looks; and to be ticked on the review page, and to be added automatically
    private static final float SURE = 0.3f;
    private static final float SURE_WITH_MANY = 0.2f;
    private static final int MANY = 4;
    private static final float SURE_TICKED = 0.5f;
    private static final float SURE_AUTOMATIC = 0.7f;
    // of the videos on the page of one category, which the user goes through from the top: the ones that have
    // less than that hardly have anything in common with the category
    static final double LIKELY = 0.05;

    // in the default preferences
    private static final String KEY_AUTOMATIC = "category_suggestions_automatic";
    private static final String KEY_GROUP_SIZE = "category_suggestions_group_size";
    // the state of the library and the tags after the last time suggestions were added automatically
    private static final String KEY_DONE = "category_suggestions_done";

    private static final Uri VIDEOS = VideoStore.Video.Media.EXTERNAL_CONTENT_URI;
    private static final Uri THUMBNAILS = VideoStore.Video.Thumbnails.EXTERNAL_CONTENT_URI;

    /** How far something that takes long is. */
    static final class Progress {
        /** With how many are done, and of how many. */
        @StringRes
        final int text;
        final int done;
        final int total;

        Progress(int text, int done, int total) {
            this.text = text;
            this.done = done;
            this.total = total;
        }
    }

    /** Everything there is to review, in groups, the surest first. */
    static final class Review {
        /** The last groups have the videos without a suggestion. */
        final List<ReviewGroup> withoutCategories = new ArrayList<>();
        final List<ReviewGroup> withCategories = new ArrayList<>();
        /** Their suggestions are the categories that were added automatically. */
        final List<ReviewGroup> added = new ArrayList<>();
        /** The categories that each category brings along (VideoTagsDb.getLinks). */
        Map<Long, Set<Long>> links = Collections.emptyMap();
        /**
         * How many thumbnails were looked at, how many videos have their screenshots, and how many were listened to:
         * each until nearly all are, and only if any are read.
         */
        final List<Progress> readings = new ArrayList<>();
    }

    /** The videos of the media library and their links. */
    private static final class Library {
        final String state;
        final List<Long> ids = new ArrayList<>();
        final List<String> paths = new ArrayList<>();
        final Map<String, Integer> indexes = new HashMap<>();
        List<Neighbours> links;
        // one or the other: with their screenshots both are big
        private List<VideoLikeness.Features> mVideos = new ArrayList<>();
        private VideoLikeness mLikeness;

        Library(String state) {
            this.state = state;
        }

        VideoLikeness likeness() {
            if (mLikeness == null) {
                long start = SystemClock.elapsedRealtime();
                mLikeness = new VideoLikeness(mVideos);
                mVideos = null;
                if (log.isDebugEnabled()) log.debug("likeness: {} ms", SystemClock.elapsedRealtime() - start);
            }
            return mLikeness;
        }
    }

    /** The categories of the videos, by their index in the library, and what they tell of the others. */
    private static final class Tags {
        final String state;
        final List<VideoTagsDb.Category> categories;
        final Map<Long, Integer> indexes = new HashMap<>();
        /** All the ones of each video, the automatic ones too. */
        int[][] all;
        /** Without the automatic ones: nobody checked those yet, so they tell nothing of other videos. */
        int[][] checked;
        /** The ones the user took off each video or refused for it. */
        int[][] refused;
        LabelSpreading spreading;

        Tags(String state, List<VideoTagsDb.Category> categories) {
            this.state = state;
            this.categories = categories;
            for (int i = 0; i < categories.size(); i++) indexes.put(categories.get(i).id, i);
        }

        int[] indexes(Collection<Long> ids) {
            return ids.stream().filter(indexes::containsKey).mapToInt(indexes::get).toArray();
        }

        List<VideoTagsDb.Category> get(List<Integer> indexes) {
            List<VideoTagsDb.Category> found = new ArrayList<>();
            for (int index : indexes) found.add(categories.get(index));
            return found;
        }
    }

    // less urgent than what the pages show
    private static final Worker sWorker = new Worker(Thread.NORM_PRIORITY - 1);
    private static volatile Progress sProgress;

    private static Library sLibrary;
    private static Tags sTags;

    private CategorySuggestions() {
    }

    /** @return whether the surest suggestions are added to the videos without categories by themselves */
    static boolean isAutomatic(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_AUTOMATIC, false);
    }

    static void setAutomatic(Context context, boolean automatic) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY_AUTOMATIC, automatic).apply();
    }

    static final int MIN_GROUP_SIZE = 2;
    static final int MAX_GROUP_SIZE = 50;
    private static final int GROUP_SIZE = 10;

    /** @return how many videos a group to review has at most */
    static int getGroupSize(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getInt(KEY_GROUP_SIZE, GROUP_SIZE);
    }

    static void setGroupSize(Context context, int size) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putInt(KEY_GROUP_SIZE, size).apply();
    }

    /** @return the long part of the work under way, or null */
    static Progress getProgress() {
        return sProgress;
    }

    /**
     * Finds the categories the video may belong to in the background.
     * @param done gets them on the main thread, unless cancelled
     * @return what cancels it
     */
    public static Runnable load(Context context, String path, Consumer<List<VideoTagsDb.Category>> done) {
        Context appContext = context.getApplicationContext();
        return sWorker.load(() -> forVideo(appContext, path), Collections.emptyList(), done);
    }

    /** The same for everything there is to review. */
    static Runnable loadReview(Context context, Consumer<Review> done) {
        Context appContext = context.getApplicationContext();
        return sWorker.load(() -> review(appContext), new Review(), done);
    }

    /**
     * Changes the categories of videos in the background, before what is asked for later.
     * @param change gives what takes it back, or null if nothing was done
     * @param done gets that on the main thread
     */
    static void change(Context context, Function<Context, VideoTagsDb.Undo> change, Consumer<VideoTagsDb.Undo> done) {
        Context appContext = context.getApplicationContext();
        sWorker.load(() -> change.apply(appContext), null, done);
    }

    /**
     * Adds the surest suggestions in the background if the user chose so.
     * @param done gets how many videos got one, on the main thread
     */
    static void addAutomatically(Context context, Consumer<Integer> done) {
        Context appContext = context.getApplicationContext();
        sWorker.load(() -> addAutomatically(appContext), 0, done);
    }

    /**
     * Adds the surest suggestions in the background if the user chose so, once the main thread has nothing
     * left to do, and tells how many videos got one.
     */
    public static void addAutomaticallyWhenIdle(Context context) {
        if (!isAutomatic(context)) return;
        Context appContext = context.getApplicationContext();
        Looper.myQueue().addIdleHandler(() -> {
            addAutomatically(appContext, added -> {
                if (added > 0) Toast.makeText(appContext, appContext.getResources()
                        .getQuantityString(R.plurals.category_suggestions_added, added, added), Toast.LENGTH_LONG).show();
            });
            return false;
        });
    }

    /** @return the categories to suggest for the video at that path, the surest first */
    static synchronized List<VideoTagsDb.Category> forVideo(Context context, String path) {
        refresh(context);
        Integer video = sLibrary.indexes.get(path);
        if (video == null) return Collections.emptyList();
        List<Integer> categories = new ArrayList<>();
        for (Suggestion suggestion : suggest(video)) categories.add(suggestion.category);
        return sTags.get(categories);
    }

    /** @return the categories to suggest for that video, the surest first */
    private static List<Suggestion> suggest(int video) {
        float[] confidences = sTags.spreading.confidences(video);
        for (int category : sTags.all[video]) confidences[category] = 0;
        for (int category : sTags.refused[video]) confidences[category] = 0;
        return surest(confidences, getLimit(sTags.all[video].length));
    }

    /**
     * What spreads along the links finds few videos for a category that has a few, so these are compared with
     * its videos too. And unlike the other suggestions, they don't depend on how many videos were refused: that
     * lowers all of them alike.
     * @param selection the condition of the videos that may be among them, on the media library's video table
     * @return the ids of the videos that may belong to the category, the likeliest first, at most limit
     */
    static synchronized List<Long> forCategory(Context context, long categoryId, String selection, int limit) {
        refresh(context);
        Integer category = sTags.indexes.get(categoryId);
        if (category == null) return Collections.emptyList();
        long start = SystemClock.elapsedRealtime();
        Set<Long> shown = Recommendations.readIds(context, selection);
        double[] scores = CategoryLikeness.of(sLibrary.likeness(), having(sTags.checked, category), having(sTags.refused, category));
        for (int video = 0; video < scores.length; video++) scores[video] += sTags.spreading.confidence(video, category);
        List<Long> found = IntStream.range(0, scores.length)
                .filter(video -> scores[video] >= LIKELY && !contains(sTags.all[video], category)
                        && !contains(sTags.refused[video], category) && shown.contains(sLibrary.ids.get(video)))
                .boxed().sorted((a, b) -> Double.compare(scores[b], scores[a])).limit(limit)
                .map(sLibrary.ids::get).collect(Collectors.toList());
        if (log.isDebugEnabled()) log.debug("forCategory: {} videos {} ms", found.size(), SystemClock.elapsedRealtime() - start);
        return found;
    }

    /** @return the videos that have the category among these */
    private static int[] having(int[][] categories, int category) {
        return IntStream.range(0, categories.length).filter(video -> contains(categories[video], category)).toArray();
    }

    private static boolean contains(int[] categories, int category) {
        for (int other : categories) if (other == category) return true;
        return false;
    }

    /** @return how sure a suggestion is at least for a video with that many categories */
    static float getLimit(int categories) {
        return categories < MANY ? SURE : SURE_WITH_MANY;
    }

    /** @return the same for every video of the library */
    private static List<List<Suggestion>> suggestAll() {
        List<List<Suggestion>> all = new ArrayList<>(Collections.nCopies(sLibrary.paths.size(), null));
        Parallel.forEach(all.size(), video -> all.set(video, suggest(video)));
        return all;
    }

    private static List<Suggestion> surest(float[] confidences, float limit) {
        List<Suggestion> suggestions = new ArrayList<>();
        for (int category = 0; category < confidences.length; category++)
            if (confidences[category] >= limit) suggestions.add(new Suggestion(category, confidences[category]));
        suggestions.sort((a, b) -> Float.compare(b.confidence, a.confidence));
        return suggestions.size() > MAX_SUGGESTIONS ? suggestions.subList(0, MAX_SUGGESTIONS) : suggestions;
    }

    static synchronized Review review(Context context) {
        refreshLibrary(context);
        Review review = new Review();
        // none of these needs another one
        Parallel.forEach(3, i -> {
            if (i == 0) refreshTags(context);
            else if (i == 1) sLibrary.likeness();
            else countReadings(context, review.readings);
        });
        long start = SystemClock.elapsedRealtime();
        review.links = VideoTagsDb.INSTANCE.getLinks(context);
        Map<String, List<Long>> automatic = VideoTagsDb.INSTANCE.getAutomatic(context);
        Map<Integer, List<Suggestion>> without = new LinkedHashMap<>();
        Map<Integer, List<Suggestion>> with = new LinkedHashMap<>();
        Map<Integer, List<Suggestion>> added = new LinkedHashMap<>();
        List<Integer> none = new ArrayList<>();
        List<List<Suggestion>> all = suggestAll();
        for (int video = 0; video < all.size(); video++) {
            List<Long> toCheck = automatic.get(sLibrary.paths.get(video));
            if (toCheck != null) {
                float[] confidences = sTags.spreading.confidences(video);
                List<Suggestion> given = new ArrayList<>();
                for (int category : sTags.indexes(toCheck)) given.add(new Suggestion(category, confidences[category]));
                given.sort((a, b) -> Float.compare(b.confidence, a.confidence));
                if (!given.isEmpty()) added.put(video, given);
                continue;
            }
            List<Suggestion> suggestions = all.get(video);
            boolean hasNone = sTags.all[video].length == 0;
            if (!suggestions.isEmpty()) (hasNone ? without : with).put(video, suggestions);
            else if (hasNone) none.add(video);
        }
        long suggested = SystemClock.elapsedRealtime();
        List<Long> ids = new ArrayList<>();
        for (Map<Integer, List<Suggestion>> videos : List.of(without, with, added))
            for (int video : videos.keySet()) ids.add(sLibrary.ids.get(video));
        for (int video : none) ids.add(sLibrary.ids.get(video));
        Map<Long, Video> videos = new HashMap<>();
        for (Video video : Recommendations.readVideos(context, ids)) videos.put(video.getId(), video);
        long read = SystemClock.elapsedRealtime();
        int size = getGroupSize(context);
        group(without, videos, SURE_TICKED, size, review.withoutCategories);
        group(with, videos, SURE_TICKED, size, review.withCategories);
        group(added, videos, 0, size, review.added);
        none.removeIf(video -> !videos.containsKey(sLibrary.ids.get(video)));
        for (List<Integer> group : SuggestionGroups.group(none, sLibrary.links, sLibrary.likeness(), size)) {
            List<Video> shown = new ArrayList<>();
            for (int video : group) shown.add(videos.get(sLibrary.ids.get(video)));
            review.withoutCategories.add(new ReviewGroup(Collections.emptyList(), shown, new HashSet<>()));
        }
        if (log.isDebugEnabled()) log.debug("review: suggestions {} ms, {} videos {} ms, groups {} ms", suggested - start,
                videos.size(), read - suggested, SystemClock.elapsedRealtime() - read);
        return review;
    }

    /**
     * @param videos the ones to show, by id: a video that is hidden is not there
     * @param ticked how sure the first suggestion of a ticked video is at least
     * @param size how many videos a group has at most
     */
    private static void group(Map<Integer, List<Suggestion>> suggestions, Map<Long, Video> videos, float ticked, int size,
                              List<ReviewGroup> groups) {
        Map<Integer, Suggestion> firsts = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<Suggestion>> video : suggestions.entrySet())
            if (videos.containsKey(sLibrary.ids.get(video.getKey()))) firsts.put(video.getKey(), video.getValue().get(0));
        if (firsts.isEmpty()) return;
        for (SuggestionGroups.Group group : SuggestionGroups.group(firsts, sLibrary.links, sLibrary.likeness(), size)) {
            List<Video> shown = new ArrayList<>();
            Set<String> chosen = new HashSet<>();
            float[] sums = new float[sTags.categories.size()];
            for (int index : group.videos) {
                Video video = videos.get(sLibrary.ids.get(index));
                shown.add(video);
                if (firsts.get(index).confidence >= ticked) chosen.add(video.getFilePath());
                for (Suggestion suggestion : suggestions.get(index)) sums[suggestion.category] += suggestion.confidence;
            }
            sums[group.category] = Float.MAX_VALUE; // the one they share is first
            List<Integer> categories = new ArrayList<>();
            for (Suggestion suggestion : surest(sums, Float.MIN_VALUE)) categories.add(suggestion.category);
            groups.add(new ReviewGroup(sTags.get(categories), shown, chosen));
        }
    }

    /**
     * Puts the videos without categories in the one that is suggested first for them if it is sure enough,
     * where no file name rule gives one, if the user chose so.
     * @return how many videos got one
     */
    static synchronized int addAutomatically(Context context) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        if (!isAutomatic(context)
                || (readState(context) + readTagsState(context)).equals(preferences.getString(KEY_DONE, null))) return 0;
        refresh(context);
        Map<String, Long> sure = new LinkedHashMap<>();
        List<List<Suggestion>> all = suggestAll();
        for (int video = 0; video < all.size(); video++) {
            if (sTags.all[video].length > 0) continue;
            List<Suggestion> suggestions = all.get(video);
            if (!suggestions.isEmpty() && suggestions.get(0).confidence >= SURE_AUTOMATIC)
                sure.put(sLibrary.paths.get(video), sTags.categories.get(suggestions.get(0).category).id);
        }
        CategoryAutoTagger.syncPaths(context, sure.keySet());
        int added = VideoTagsDb.INSTANCE.addAutomatic(context, sure);
        // what was added suggests nothing by itself: there is nothing more to do in that state
        preferences.edit().putString(KEY_DONE, sLibrary.state + readTagsState(context)).apply();
        if (log.isDebugEnabled()) log.debug("addAutomatically: {} videos", added);
        return added;
    }

    /** Brings what is in memory up to date with the library and the categories. */
    private static void refresh(Context context) {
        refreshLibrary(context);
        refreshTags(context);
    }

    private static void refreshLibrary(Context context) {
        String state = readState(context);
        if (sLibrary == null || !state.equals(sLibrary.state)) {
            sLibrary = null;
            sTags = null;
            sLibrary = readLibrary(context, state);
        }
    }

    private static void refreshTags(Context context) {
        String tagsState = readTagsState(context);
        if (sTags == null || !tagsState.equals(sTags.state)) sTags = readTags(context, tagsState);
    }

    private static String readTagsState(Context context) {
        return VideoTagsDb.INSTANCE.getTagsState(context) + " " + VideoTagsDb.INSTANCE.getRefusedState(context);
    }

    private static String readState(Context context) {
        return readState(context, VIDEOS) + " " + readState(context, THUMBNAILS) + " "
                + getScreenshots(context).getSteps() + " " + getSounds(context).getSteps() + " " + getSeen(context).getSteps() + " ";
    }

    private static SavedScreenshots getScreenshots(Context context) {
        return new SavedScreenshots(ScreenshotsJob.getFolder(context));
    }

    private static SavedScreenshots getSounds(Context context) {
        return Sounds.saved(ScreenshotsJob.getFolder(context));
    }

    private static SavedScreenshots getSeen(Context context) {
        return PictureModel.saved(ScreenshotsJob.getFolder(context));
    }

    private static Map<String, byte[]> read(SavedScreenshots saved) {
        try {
            return saved.read();
        } catch (IOException e) {
            log.warn("read: without them", e);
            return Collections.emptyMap();
        }
    }

    private static void countReadings(Context context, List<Progress> readings) {
        Map<String, Long> videos = ScreenshotsJob.readVideos(context);
        Map<String, Long> having = new HashMap<>(videos);
        having.keySet().retainAll(Thumbnails.byPath(context).keySet());
        count(having, getSeen(context), R.string.category_suggestions_seen, readings);
        count(videos, getScreenshots(context), R.string.category_suggestions_screenshots, readings);
        count(videos, getSounds(context), R.string.category_suggestions_sounds, readings);
    }

    /** Adds how many of the videos are in that file, unless nearly all are. */
    private static void count(Map<String, Long> videos, SavedScreenshots saved, @StringRes int text, List<Progress> readings) {
        Set<String> read = read(saved).keySet();
        int done = 0;
        for (Map.Entry<String, Long> video : videos.entrySet())
            if (read.contains(SavedScreenshots.key(video.getKey(), video.getValue()))) done++;
        if (!SavedScreenshots.areNearlyAll(done, videos.size())) readings.add(new Progress(text, done, videos.size()));
    }

    // what comes gets a higher id than what was there before
    private static String readState(Context context, Uri table) {
        try (Cursor c = context.getContentResolver().query(table, new String[]{"COUNT(*)", "MAX(_id)"}, null, null, null)) {
            return c != null && c.moveToFirst() ? c.getLong(0) + " " + c.getLong(1) : "";
        }
    }

    private static Library readLibrary(Context context, String state) {
        long start = SystemClock.elapsedRealtime();
        File folder = new File(context.getCacheDir(), "category_suggestions");
        Library library = new Library(state);
        Map<Long, File> thumbnails = Thumbnails.byId(context);
        try {
            Map<String, byte[]> pictures = SavedPictures.read(new ArrayList<>(thumbnails.values()),
                    new RecordFile(new File(folder, "pictures")), PictureEdges::read,
                    (done, total) -> sProgress = new Progress(R.string.category_suggestions_thumbnails, done, total));
            long picturesRead = SystemClock.elapsedRealtime();
            try (Cursor c = context.getContentResolver().query(VIDEOS, new String[]{VideoStore.Video.VideoColumns._ID,
                    VideoStore.MediaColumns.DATA, MediaStore.Video.VideoColumns.WIDTH, MediaStore.Video.VideoColumns.HEIGHT,
                    VideoStore.MediaColumns.SIZE, VideoStore.MediaColumns.DATE_MODIFIED}, null, null, null)) {
                int count = c == null ? 0 : c.getCount();
                Map<String, byte[]> screenshots = SavedScreenshots.settled(read(getScreenshots(context)), count);
                Map<String, byte[]> sounds = SavedScreenshots.settled(read(getSounds(context)), count);
                Map<String, byte[]> seen = SavedScreenshots.settled(read(getSeen(context)), thumbnails.size());
                while (c != null && c.moveToNext()) {
                    String path = c.getString(1);
                    if (path == null) continue;
                    File thumbnail = thumbnails.get(c.getLong(0));
                    library.indexes.put(path, library.ids.size());
                    library.ids.add(c.getLong(0));
                    library.paths.add(path);
                    String key = SavedScreenshots.key(path, c.getLong(4));
                    library.mVideos.add(new VideoLikeness.Features(path, c.getInt(2), c.getInt(3), c.getLong(4), c.getLong(5),
                            thumbnail == null ? null : pictures.get(thumbnail.getName()),
                            known(screenshots.get(key)), known(sounds.get(key)), known(seen.get(key))));
                }
            }
            long videosRead = SystemClock.elapsedRealtime();
            library.links = SavedLinks.find(library.ids, library.mVideos, LINKS, library::likeness,
                    new RecordFile(new File(folder, "links")),
                    (done, total) -> sProgress = new Progress(R.string.category_suggestions_comparing, done, total));
            if (log.isDebugEnabled()) log.debug("readLibrary: pictures {} ms, {} videos {} ms, links {} ms", picturesRead - start,
                    library.ids.size(), videosRead - picturesRead, SystemClock.elapsedRealtime() - videosRead);
        } finally {
            sProgress = null;
        }
        return library;
    }

    /** @return null for a video that can't be read or has none */
    private static byte[] known(byte[] values) {
        return values == null || values.length == 0 ? null : values;
    }

    private static Tags readTags(Context context, String state) {
        long start = SystemClock.elapsedRealtime();
        Tags tags = new Tags(state, VideoTagsDb.INSTANCE.getAllCategories(context));
        Map<String, List<Long>> ids = VideoTagsDb.INSTANCE.getCategoryIds(context);
        Map<String, List<Long>> automatic = VideoTagsDb.INSTANCE.getAutomatic(context);
        Map<String, Set<Long>> refused = VideoTagsDb.INSTANCE.getRefused(context);
        int count = sLibrary.paths.size();
        tags.all = new int[count][];
        tags.checked = new int[count][];
        tags.refused = new int[count][];
        for (int video = 0; video < count; video++) {
            String path = sLibrary.paths.get(video);
            List<Long> all = ids.getOrDefault(path, Collections.emptyList());
            tags.all[video] = tags.indexes(all);
            tags.refused[video] = tags.indexes(refused.getOrDefault(path, Collections.emptySet()));
            tags.checked[video] = tags.all[video];
            if (!automatic.containsKey(path)) continue;
            List<Long> checked = new ArrayList<>(all);
            checked.removeAll(automatic.get(path));
            tags.checked[video] = tags.indexes(checked);
        }
        long read = SystemClock.elapsedRealtime();
        tags.spreading = new LabelSpreading(sLibrary.links, tags.checked, tags.refused, tags.categories.size());
        if (log.isDebugEnabled()) log.debug("readTags: read {} ms, spread {} ms", read - start, SystemClock.elapsedRealtime() - read);
        return tags;
    }

    /** Leaves out what is in memory, for the tests. */
    static synchronized void forget() {
        sLibrary = null;
        sTags = null;
    }
}
