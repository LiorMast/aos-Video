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
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.preference.PreferenceManager;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.mappers.VideoCursorMapper;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.browser.loader.VideoLoader;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediaprovider.video.LoaderUtils;
import com.archos.mediaprovider.video.VideoStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongPredicate;

/**
 * The library videos to recommend for one of them (RecommendationIndex), with the weights chosen on the
 * settings screen (RecommendationSettingsActivity). Making the index of the library takes a few seconds:
 * it stays in memory, made when the app starts (prepare). Each list is given at once from it, with the
 * categories of its video, the likes and the watched videos as they are now; then the index is made
 * again if videos or tags were added or removed, for the next lists.
 */
public final class Recommendations {

    private static final Logger log = LoggerFactory.getLogger(Recommendations.class);

    // the settings, in the default preferences (res/xml/preferences_recommendations.xml)
    static final String KEY_ROW_LENGTH = "recommended_row_length";
    static final String KEY_CATEGORIES = "recommended_weight_categories";
    static final String KEY_NAMES = "recommended_weight_names";
    static final String KEY_HABITS = "recommended_weight_habits";

    // a video of the index may be hidden or deleted by now: that many more are looked up
    private static final int SPARE_VIDEOS = 10;
    // the videos are grouped again once one in that many videos or tags came or went
    private static final int GROUPED_AGAIN_AFTER = 100;

    private static final Uri VIDEOS = VideoStore.Video.Media.EXTERNAL_CONTENT_URI;
    private static final String WATCHED = VideoStore.Video.VideoColumns.ARCHOS_LAST_TIME_PLAYED + " > 0 OR "
            + VideoStore.Video.VideoColumns.ARCHOS_WATCH_COUNT + " > 0 OR "
            + VideoStore.Video.VideoColumns.ARCHOS_TRAKT_SEEN + " > 0";

    private static final Worker sWorker = new Worker(Thread.NORM_PRIORITY);

    private static RecommendationIndex sIndex;
    private static String sIndexState;
    private static Map<Long, Integer> sGroups = Collections.emptyMap();
    // how many videos and tags there were when they were grouped
    private static long sGroupedVideos;
    private static long sGroupedTags;

    private Recommendations() {
    }

    /** @return how many videos the row of the details page shows at most, 0 for no row */
    public static int getRowLength(Context context) {
        return get(context, KEY_ROW_LENGTH, R.integer.recommended_row_length_default);
    }

    public static Weights getWeights(Context context) {
        return new Weights(get(context, KEY_CATEGORIES, R.integer.recommended_weight_categories_default),
                get(context, KEY_NAMES, R.integer.recommended_weight_names_default),
                get(context, KEY_HABITS, R.integer.recommended_weight_habits_default));
    }

    private static int get(Context context, String key, int defaultResource) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        return preferences.getInt(key, context.getResources().getInteger(defaultResource));
    }

    /**
     * Gets ready in the background, so that the first list doesn't have to wait. It starts once the main
     * thread, to call this on, has nothing left to do: the first page comes before.
     */
    public static void prepare(Context context) {
        if (getRowLength(context) == 0 || getWeights(context).areZero()) return;
        Context appContext = context.getApplicationContext();
        sWorker.executeWhenIdle(() -> update(appContext));
    }

    /**
     * Finds the videos to recommend for that one in the background.
     * @param done gets them on the main thread, unless cancelled
     * @return what cancels it
     */
    public static Runnable load(Context context, Video video, int limit, Consumer<List<Video>> done) {
        Context appContext = context.getApplicationContext();
        Runnable cancel = sWorker.load(() -> forVideo(appContext, video.getId(), video.getFilePath(), limit),
                Collections.emptyList(), done);
        sWorker.execute(() -> update(appContext));
        return cancel;
    }

    /** @return at most limit videos, the first ones to show first */
    static synchronized List<Video> forVideo(Context context, long id, String path, int limit) {
        if (limit <= 0) return Collections.emptyList();
        long start = SystemClock.elapsedRealtime();
        List<Video> videos = readVideos(context, rank(context, id, path, limit + SPARE_VIDEOS, other -> true));
        if (log.isDebugEnabled()) log.debug("forVideo: {} videos {} ms", videos.size(), SystemClock.elapsedRealtime() - start);
        return videos.size() > limit ? new ArrayList<>(videos.subList(0, limit)) : videos;
    }

    /**
     * The same for a page that keeps some videos only. The index is then brought up to date in the background.
     * @param selection the condition of the videos it keeps, on the media library's video table
     * @return their ids, the first ones to show first
     */
    static List<Long> forVideo(Context context, long id, String path, String selection, int limit) {
        List<Long> ids = rank(context, id, path, limit, readIds(context, selection)::contains);
        Context appContext = context.getApplicationContext();
        sWorker.execute(() -> update(appContext));
        return ids;
    }

    private static synchronized List<Long> rank(Context context, long id, String path, int limit, LongPredicate shown) {
        Weights weights = getWeights(context);
        if (weights.areZero()) return Collections.emptyList();
        if (sIndex == null) refreshIndex(context);
        List<Long> categories = new ArrayList<>();
        for (VideoTagsDb.Category category : VideoTagsDb.INSTANCE.getCategories(context, path)) categories.add(category.id);
        return sIndex.rank(new RecommendationIndex.Item(id, path, categories), readHabits(context), sGroups, weights, limit, shown);
    }

    /** @return the ids of the videos of the media library that meet the condition */
    static Set<Long> readIds(Context context, String selection) {
        Set<Long> ids = new HashSet<>();
        try (Cursor c = context.getContentResolver().query(VIDEOS, new String[]{VideoStore.Video.VideoColumns._ID},
                selection, null, null)) {
            while (c != null && c.moveToNext()) ids.add(c.getLong(0));
        }
        return ids;
    }

    /** @return the paths of the videos with these ids that are in the media library */
    static Map<Long, String> readPaths(Context context, List<Long> ids) {
        Map<Long, String> paths = new HashMap<>();
        try (Cursor c = context.getContentResolver().query(VIDEOS, new String[]{VideoStore.Video.VideoColumns._ID,
                VideoStore.MediaColumns.DATA}, VideoStore.Video.VideoColumns._ID + " IN (" + TextUtils.join(",", ids) + ")", null, null)) {
            while (c != null && c.moveToNext()) paths.put(c.getLong(0), c.getString(1));
        }
        return paths;
    }

    /** Brings the index and the groups up to date with the library. */
    static synchronized void update(Context context) {
        try {
            refreshIndex(context);
            refreshGroups(context);
        } catch (RuntimeException e) {
            log.warn("update: kept as it was", e);
        }
    }

    private static void refreshIndex(Context context) {
        String state = countVideos(context) + " " + VideoTagsDb.INSTANCE.getTagsState(context);
        if (sIndex != null && state.equals(sIndexState)) return;
        long start = SystemClock.elapsedRealtime();
        Map<String, List<Long>> categories = VideoTagsDb.INSTANCE.getCategoryIds(context);
        long tagsRead = SystemClock.elapsedRealtime();
        List<RecommendationIndex.Item> videos = new ArrayList<>();
        try (Cursor c = context.getContentResolver().query(VIDEOS, new String[]{VideoStore.Video.VideoColumns._ID,
                VideoStore.MediaColumns.DATA}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String path = c.getString(1);
                if (path == null) continue;
                videos.add(new RecommendationIndex.Item(c.getLong(0), path,
                        categories.getOrDefault(path, Collections.emptyList())));
            }
        }
        long videosRead = SystemClock.elapsedRealtime();
        sIndex = new RecommendationIndex(videos);
        sIndexState = state;
        if (log.isDebugEnabled()) log.debug("refreshIndex: tags {} ms, videos {} ms, index {} ms", tagsRead - start,
                videosRead - tagsRead, SystemClock.elapsedRealtime() - videosRead);
    }

    /** Groups the videos of the index if that was not done yet, or if enough of them changed. */
    private static void refreshGroups(Context context) {
        long videos = sIndex.size();
        long tags = VideoTagsDb.INSTANCE.countTags(context);
        if (!sGroups.isEmpty() && Math.abs(videos - sGroupedVideos) * GROUPED_AGAIN_AFTER <= videos
                && Math.abs(tags - sGroupedTags) * GROUPED_AGAIN_AFTER <= tags) return;
        long start = SystemClock.elapsedRealtime();
        sGroups = sIndex.group();
        sGroupedVideos = videos;
        sGroupedTags = tags;
        if (log.isDebugEnabled()) log.debug("refreshGroups: {} videos {} ms", videos, SystemClock.elapsedRealtime() - start);
    }

    // a video that comes gets a higher id than the ones before
    private static String countVideos(Context context) {
        try (Cursor c = context.getContentResolver().query(VIDEOS, new String[]{"COUNT(*)",
                "MAX(" + VideoStore.Video.VideoColumns._ID + ")"}, null, null, null)) {
            return c != null && c.moveToFirst() ? c.getLong(0) + " " + c.getLong(1) : "";
        }
    }

    private static WatchingHabits readHabits(Context context) {
        WatchingHabits habits = new WatchingHabits();
        try (Cursor c = context.getContentResolver().query(VIDEOS, new String[]{VideoStore.Video.VideoColumns._ID,
                VideoStore.Video.VideoColumns.ARCHOS_WATCH_COUNT}, WATCHED, null, null)) {
            while (c != null && c.moveToNext()) habits.addWatched(c.getLong(0), c.getInt(1));
        }
        for (long id : sIndex.findIds(VideoTagsDb.INSTANCE.findPaths(context, true, Collections.emptyList())))
            habits.addLiked(id);
        return habits;
    }

    /** @return the videos with these ids that are there and not hidden, in the order of the ids */
    static List<Video> readVideos(Context context, List<Long> ids) {
        if (ids.isEmpty()) return Collections.emptyList();
        Map<Long, Video> byId = new HashMap<>();
        String selection = VideoStore.Video.VideoColumns._ID + " IN (" + TextUtils.join(",", ids) + ")";
        if (LoaderUtils.mustHideUserHiddenObjects()) selection += " AND " + LoaderUtils.HIDE_USER_HIDDEN_FILTER;
        try (Cursor c = context.getContentResolver().query(VIDEOS, VideoLoader.mProjection, selection, null, null)) {
            if (c == null) return Collections.emptyList();
            VideoCursorMapper mapper = new VideoCursorMapper();
            mapper.publicBindColumns(c);
            while (c.moveToNext()) {
                Video video = (Video) mapper.publicBind(c);
                byId.put(video.getId(), video);
            }
        }
        List<Video> videos = new ArrayList<>();
        for (Long id : ids) if (byId.containsKey(id)) videos.add(byId.get(id));
        return videos;
    }

    /** Leaves out what is in memory, for the tests. */
    static synchronized void forget() {
        sIndex = null;
        sGroups = Collections.emptyMap();
    }
}
