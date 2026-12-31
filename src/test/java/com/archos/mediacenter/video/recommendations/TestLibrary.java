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
import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.os.Looper;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediaprovider.video.VideoOpenHelper;
import com.archos.mediaprovider.video.VideoStore;

import org.junit.rules.ExternalResource;
import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * An empty media library with the real schema (VideoOpenHelper), and an empty VideoTagsDb. What a video is
 * like comes from its word: videos with another word have nothing in common.
 */
final class TestLibrary extends ExternalResource {

    Context context;
    SQLiteDatabase db;
    final VideoTagsDb tags = VideoTagsDb.INSTANCE;
    private VideoOpenHelper mHelper;
    private ActivityController<?> mController;

    @Override
    protected void before() {
        context = ApplicationProvider.getApplicationContext();
        tags.close();
        context.deleteDatabase(VideoTagsDb.DATABASE_NAME);
        mHelper = new VideoOpenHelper(context);
        db = mHelper.getWritableDatabase();
        RecommendationsTest.LibraryProvider.sDatabase = db;
        RecommendationsTest.LibraryProvider.sOnQuery = columns -> { };
        Robolectric.buildContentProvider(RecommendationsTest.LibraryProvider.class).create(VideoStore.AUTHORITY);
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit();
        CategorySuggestions.forget();
        Recommendations.forget();
    }

    /** @return the page once it is open; it is closed after the test */
    <T extends Activity> T open(ActivityController<T> controller) {
        mController = controller;
        return controller.setup().get();
    }

    @Override
    protected void after() {
        if (mController != null) {
            // a message of the next test would wait for the one on this page to go
            mController.pause().stop().destroy();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        tags.close();
        mHelper.close();
    }

    // the pattern of the file (shape of the name, extension, resolution, size) is the one of its word
    static String path(String word, long id) {
        return "smb://nas/videos/" + word + "-".repeat(word.length()) + id + "." + word;
    }

    void addVideo(long id, String word, String... categories) {
        ContentValues values = new ContentValues();
        values.put(VideoStore.Video.VideoColumns._ID, id);
        values.put(VideoStore.MediaColumns.DATA, path(word, id));
        values.put(VideoStore.MediaColumns.TITLE, "Video " + id);
        values.put(VideoStore.MediaColumns.WIDTH, word.length());
        values.put(VideoStore.MediaColumns.SIZE, 1L << word.length());
        // each one saved at a time of its own
        values.put(VideoStore.MediaColumns.DATE_MODIFIED, 1700000000L + id * 100000);
        values.put("media_type", 3);
        values.put("volume_hidden", 0);
        db.insertOrThrow(VideoOpenHelper.FILES_TABLE_NAME, null, values);
        for (String category : categories) tags.addToCategory(context, path(word, id), category);
    }

    /** @param even black and white stripes, down or across */
    void addThumbnail(long id, boolean even) throws IOException {
        File file = new File(context.getCacheDir(), id + ".jpg");
        int[] pixels = new int[128 * 72];
        for (int i = 0; i < pixels.length; i++)
            pixels[i] = (even ? i % 128 : i / 128) / 16 % 2 == 0 ? 0xff000000 : 0xffffffff;
        try (FileOutputStream out = new FileOutputStream(file)) {
            Bitmap.createBitmap(pixels, 128, 72, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, out);
        }
        ContentValues values = new ContentValues();
        values.put(VideoStore.Video.Thumbnails.VIDEO_ID, id);
        values.put(VideoStore.Video.Thumbnails.DATA, file.getPath());
        db.insertOrThrow(VideoOpenHelper.VIDEOTHUMBNAIL_TABLE_NAME, null, values);
    }

    long id(String category) {
        for (VideoTagsDb.Category c : tags.getAllCategories(context)) if (c.name.equals(category)) return c.id;
        throw new AssertionError("no category " + category);
    }

    /** @return the names of the categories the video is in */
    Set<String> categories(String word, long id) {
        return names(tags.getCategories(context, path(word, id)));
    }

    static Set<String> names(List<VideoTagsDb.Category> categories) {
        Set<String> names = new HashSet<>();
        for (VideoTagsDb.Category category : categories) names.add(category.name);
        return names;
    }

    static Set<Long> ids(List<Video> videos) {
        Set<Long> ids = new HashSet<>();
        for (Video video : videos) ids.add(video.getId());
        return ids;
    }

    @SafeVarargs
    static <T> Set<T> set(T... elements) {
        return new HashSet<>(Arrays.asList(elements));
    }

    /** Waits for what the background thread gives on the main thread. */
    static void await(BooleanSupplier done) {
        for (int i = 0; i < 1000 && !done.getAsBoolean(); i++) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        if (!done.getAsBoolean()) throw new AssertionError("still not done");
    }
}
