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

import android.app.Activity;
import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.cardview.widget.CardView;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.browser.loader.VideoLoader;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediaprovider.video.VideoOpenHelper;
import com.archos.mediaprovider.video.VideoStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Recommendations over the real databases: the media library's schema (VideoOpenHelper) and VideoTagsDb. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class RecommendationsTest {

    /** Runs the queries on the video view or the thumbnails of the media library, as VideoProvider does. */
    public static class LibraryProvider extends ContentProvider {
        static SQLiteDatabase sDatabase;
        /** Called with the columns of each query, before it runs. */
        static Consumer<String[]> sOnQuery;

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
            sOnQuery.accept(projection);
            String table = uri.getPath().endsWith("/video/thumbnails") ? VideoOpenHelper.VIDEOTHUMBNAIL_TABLE_NAME
                    : VideoOpenHelper.VIDEO_VIEW_NAME;
            return sDatabase.query(table, projection, selection, args, uri.getQueryParameter("group"), null, sort);
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            throw new UnsupportedOperationException();
        }
    }

    private Context mContext;
    private VideoOpenHelper mHelper;
    private SQLiteDatabase mLibrary;
    private final VideoTagsDb mTags = VideoTagsDb.INSTANCE;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mTags.close();
        mContext.deleteDatabase(VideoTagsDb.DATABASE_NAME);
        mHelper = new VideoOpenHelper(mContext);
        mLibrary = mHelper.getWritableDatabase();
        LibraryProvider.sDatabase = mLibrary;
        LibraryProvider.sOnQuery = columns -> { };
        Robolectric.buildContentProvider(LibraryProvider.class).create(VideoStore.AUTHORITY);
        PreferenceManager.getDefaultSharedPreferences(mContext).edit().clear().commit();
        Recommendations.forget();
    }

    @After
    public void tearDown() {
        mTags.close();
        mHelper.close();
    }

    private static String path(long id) {
        return "smb://nas/videos/" + id + ".mkv";
    }

    // a video whose name shares no word with the others
    private void addVideo(long id, String... categories) {
        ContentValues values = new ContentValues();
        values.put(VideoStore.Video.VideoColumns._ID, id);
        values.put(VideoStore.MediaColumns.DATA, path(id));
        values.put(VideoStore.MediaColumns.TITLE, "Video " + id);
        values.put("media_type", 3);
        values.put("volume_hidden", 0);
        mLibrary.insertOrThrow(VideoOpenHelper.FILES_TABLE_NAME, null, values);
        for (String category : categories) mTags.addToCategory(mContext, path(id), category);
    }

    private void set(long id, String column, long value) {
        ContentValues values = new ContentValues();
        values.put(column, value);
        assertEquals(1, mLibrary.update(VideoOpenHelper.FILES_TABLE_NAME, values, "_id = " + id, null));
    }

    private void setPreference(String key, int value) {
        PreferenceManager.getDefaultSharedPreferences(mContext).edit().putInt(key, value).commit();
    }

    private List<Long> recommended(long id, int limit) {
        List<Long> ids = new ArrayList<>();
        for (Video video : Recommendations.forVideo(mContext, id, path(id), limit)) {
            assertEquals(path(video.getId()), video.getFilePath());
            ids.add(video.getId());
        }
        return ids;
    }

    private static Set<Long> set(Long... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }

    @Test
    public void theVideosOfItsCategoriesAreRecommendedTheClosestFirst() {
        addVideo(1, "Git", "Code");
        addVideo(2, "Code");
        addVideo(3, "Git", "Code");
        addVideo(4, "Cooking");
        addVideo(5, "Cooking");
        assertEquals(Arrays.asList(3L, 2L), recommended(1, 10));
    }

    @Test
    public void aHiddenVideoTakesNoPlaceInTheList() {
        for (long id = 1; id <= 6; id++) addVideo(id, "Git");
        long best = recommended(1, 3).get(0);
        set(best, VideoStore.Video.VideoColumns.ARCHOS_HIDDEN_BY_USER, 1);
        List<Long> left = recommended(1, 3);
        assertEquals(3, left.size());
        assertTrue(!left.contains(best));
    }

    @Test
    public void aPageGetsAsManyVideosAsItAsksForAmongTheOnesItKeeps() {
        for (long id = 1; id <= 9; id++) addVideo(id, "Git");
        List<Long> all = Recommendations.forVideo(mContext, 1, path(1), "1", 100);
        assertEquals("in the order of the row", recommended(1, 100), all);
        List<Long> kept = Recommendations.forVideo(mContext, 1, path(1), "_id > 4", 3);
        assertEquals(all.stream().filter(id -> id > 4).limit(3).collect(Collectors.toList()), kept);
        assertEquals(3, kept.size());
        assertEquals(Collections.emptyList(), Recommendations.forVideo(mContext, 1, path(1), "0", 3));
    }

    @Test
    public void whatChangesInTheLibraryIsTakenIntoAccountOnceUpdated() {
        addVideo(1, "Git");
        addVideo(2, "Git");
        addVideo(3);
        assertEquals(set(2L), new HashSet<>(recommended(1, 10)));
        addVideo(4, "Git");
        Recommendations.update(mContext);
        assertEquals("a new video", set(2L, 4L), new HashSet<>(recommended(1, 10)));
        mTags.addToCategory(mContext, path(3), "Git");
        Recommendations.update(mContext);
        assertEquals("a new tag", set(2L, 3L, 4L), new HashSet<>(recommended(1, 10)));
    }

    @Test
    public void aCategoryGivenToTheVideoItselfCountsWithoutAnUpdate() {
        addVideo(1);
        addVideo(2, "Git");
        addVideo(3, "Git");
        assertEquals(Collections.emptyList(), recommended(1, 10));
        mTags.addToCategory(mContext, path(1), "Git");
        assertEquals(set(2L, 3L), new HashSet<>(recommended(1, 10)));
    }

    @Test
    public void aVideoWatchedInAnyWayComesAfterTheOthers() {
        for (long id = 1; id <= 5; id++) addVideo(id, "Git");
        set(2, VideoStore.Video.VideoColumns.ARCHOS_LAST_TIME_PLAYED, 1790000000L);
        set(3, VideoStore.Video.VideoColumns.ARCHOS_WATCH_COUNT, 2);
        set(4, VideoStore.Video.VideoColumns.ARCHOS_TRAKT_SEEN, 1);
        assertEquals(5L, (long) recommended(1, 10).get(0));
    }

    @Test
    public void theVideosLikeTheLikedOnesComeFirstOnceGrouped() {
        // two kinds of videos in the same category, told apart by another one
        addVideo(1, "Code");
        for (long id = 2; id < 22; id++) addVideo(id, "Code", id % 2 == 0 ? "Git" : "Java");
        mTags.setLiked(mContext, path(3), true);
        Recommendations.update(mContext);
        for (long id : recommended(1, 10)) assertEquals("video " + id, 1, id % 2);
    }

    @Test
    public void theSettingsStartWithTheirDefaults() {
        assertEquals(12, Recommendations.getRowLength(mContext));
        Weights weights = Recommendations.getWeights(mContext);
        assertEquals(Arrays.asList(45, 30, 25), Arrays.asList(weights.categories, weights.names, weights.habits));
    }

    @Test
    public void theWeightsOfTheSettingsAreUsed() {
        addVideo(1, "Git");
        addVideo(2, "Git");
        setPreference(Recommendations.KEY_CATEGORIES, 0);
        assertEquals(Collections.emptyList(), recommended(1, 10));
        setPreference(Recommendations.KEY_CATEGORIES, 10);
        assertEquals(Collections.singletonList(2L), recommended(1, 10));
    }

    @Test(timeout = 20_000)
    public void gettingReadyWaitsForTheAppToBeShown() throws InterruptedException {
        addVideo(1, "Cooking");
        AtomicInteger queries = new AtomicInteger();
        LibraryProvider.sOnQuery = columns -> queries.incrementAndGet();

        Recommendations.prepare(mContext);
        Thread.sleep(300);
        assertEquals("while the main thread is busy", 0, queries.get());

        // Robolectric's main thread only gets idle after a message
        new Handler(Looper.getMainLooper()).post(() -> { });
        ShadowLooper.idleMainLooper();
        while (queries.get() == 0) Thread.sleep(10);
    }

    /** A details page shows its video several times while it loads. */
    @Test(timeout = 20_000)
    public void theRowAskedAgainForItsVideoGoesOnWithTheListOnItsWay() throws InterruptedException {
        addVideo(1, "Cooking");
        addVideo(2, "Cooking");
        Video video = Recommendations.forVideo(mContext, 2, path(2), 1).get(0);
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        activity.setTheme(R.style.ArchosThemeBlue);
        CardView card = (CardView) activity.getLayoutInflater().inflate(R.layout.video_info2_recommended, null);
        RecommendedVideosCard row = new RecommendedVideosCard(activity, card);
        // the full videos are read once per list: the first one waits there
        AtomicInteger lists = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        LibraryProvider.sOnQuery = columns -> {
            if (columns != VideoLoader.mProjection) return;
            lists.incrementAndGet();
            started.countDown();
            try {
                goOn.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        };

        row.show(video);
        started.await();
        row.show(video);
        goOn.countDown();
        // what comes after them is done: they are too
        AtomicBoolean done = new AtomicBoolean();
        Recommendations.load(mContext, video, 0, videos -> done.set(true));
        while (!done.get()) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(10);
        }

        assertEquals(1, lists.get());
        assertEquals(1, ((RecyclerView) card.findViewById(R.id.recommended_videos)).getAdapter().getItemCount());

        row.show(video);
        while (lists.get() < 2) Thread.sleep(10); // asked again later, e.g. back on the page: a new list
    }

    @Test
    public void nothingIsRecommendedForAnEmptyRow() {
        addVideo(1, "Git");
        addVideo(2, "Git");
        assertEquals(Collections.emptyList(), recommended(1, 0));
    }
}
