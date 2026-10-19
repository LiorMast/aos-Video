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

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class VideoTagsDbTest {

    private static final String A = "smb://nas/courses/a.mkv";
    private static final String B = "smb://nas/courses/b.mkv";
    private static final String C = "/storage/emulated/0/Movies/c.mp4";

    private Context mContext;
    private final VideoTagsDb mDb = VideoTagsDb.INSTANCE;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mDb.close();
        mContext.deleteDatabase(VideoTagsDb.DATABASE_NAME);
    }

    @After
    public void tearDown() {
        mDb.close();
    }

    private static List<String> names(List<VideoTagsDb.Category> categories) {
        List<String> names = new ArrayList<>();
        for (VideoTagsDb.Category category : categories) names.add(category.name);
        return names;
    }

    private static Set<String> set(String... paths) {
        return new HashSet<>(Arrays.asList(paths));
    }

    private long id(String name) {
        for (VideoTagsDb.Category category : mDb.getAllCategories(mContext))
            if (category.name.equals(name)) return category.id;
        throw new AssertionError("no category " + name);
    }

    @Test
    public void likeAndUnlike() {
        assertFalse(mDb.isLiked(mContext, A));
        mDb.setLiked(mContext, A, true);
        mDb.setLiked(mContext, A, true); // twice is harmless
        assertTrue(mDb.isLiked(mContext, A));
        assertFalse(mDb.isLiked(mContext, B));
        mDb.setLiked(mContext, A, false);
        assertFalse(mDb.isLiked(mContext, A));
    }

    @Test
    public void categoryNamesAreTrimmedAndMatchedWithoutCase() {
        VideoTagsDb.Category first = mDb.addToCategory(mContext, A, "  Claude ");
        VideoTagsDb.Category again = mDb.addToCategory(mContext, B, "claude");
        assertEquals("Claude", first.name);
        assertEquals(first.id, again.id);
        assertEquals(Collections.singletonList("Claude"), names(mDb.getAllCategories(mContext)));
        assertNull(mDb.addToCategory(mContext, A, "   "));
        assertNull(mDb.addToCategory(mContext, A, null));
    }

    @Test
    public void categoriesAreSortedByName() {
        mDb.addToCategory(mContext, A, "courses");
        mDb.addToCategory(mContext, A, "AWS");
        mDb.addToCategory(mContext, A, "Claude");
        mDb.addToCategory(mContext, B, "Zen");
        assertEquals(Arrays.asList("AWS", "Claude", "courses", "Zen"), names(mDb.getAllCategories(mContext)));
        assertEquals(Arrays.asList("AWS", "Claude", "courses"), names(mDb.getCategories(mContext, A)));
        assertEquals(Collections.singletonList("Zen"), names(mDb.getCategories(mContext, B)));
        assertTrue(mDb.getCategories(mContext, C).isEmpty());
    }

    @Test
    public void categoriesAreSortedByFrequencyThenName() {
        String d = "smb://nas/courses/d.mkv";
        for (String path : Arrays.asList(A, B, C)) mDb.addToCategory(mContext, path, "Git");
        mDb.addToCategory(mContext, A, "AWS");
        mDb.addToCategory(mContext, B, "AWS");
        mDb.addToCategory(mContext, A, "Courses");
        mDb.addToCategory(mContext, d, "Claude");
        assertEquals(Arrays.asList("Git", "AWS", "Claude", "Courses"), names(mDb.getAllCategories(mContext)));
        // a video's own categories keep that order
        assertEquals(Arrays.asList("Git", "AWS", "Courses"), names(mDb.getCategories(mContext, A)));

        for (String path : Arrays.asList(B, C, d)) mDb.addToCategory(mContext, path, "Courses");
        assertEquals(Arrays.asList("Courses", "Git", "AWS", "Claude"), names(mDb.getAllCategories(mContext)));
        assertEquals(Arrays.asList("Courses", "Git", "AWS"), names(mDb.getCategories(mContext, A)));

        mDb.removeFromCategory(mContext, B, id("Courses"));
        mDb.removeFromCategory(mContext, C, id("Courses"));
        assertEquals(Arrays.asList("Git", "AWS", "Courses", "Claude"), names(mDb.getAllCategories(mContext)));
    }

    @Test
    public void aCategoryIsRemovedWithItsLastVideo() {
        mDb.addToCategory(mContext, A, "Claude");
        mDb.addToCategory(mContext, B, "Claude");
        long claude = id("Claude");

        mDb.removeFromCategory(mContext, A, claude);
        assertEquals(Collections.singletonList("Claude"), names(mDb.getAllCategories(mContext)));
        assertTrue(mDb.getCategories(mContext, A).isEmpty());

        mDb.removeFromCategory(mContext, B, claude);
        assertTrue(mDb.getAllCategories(mContext).isEmpty());
    }

    @Test
    public void findPathsMatchesAnyCategoryAndLikedOnlyNarrows() {
        mDb.addToCategory(mContext, A, "Claude");
        mDb.addToCategory(mContext, B, "AWS");
        mDb.addToCategory(mContext, C, "Movies");
        mDb.setLiked(mContext, B, true);
        mDb.setLiked(mContext, "smb://nas/other/liked-only.mkv", true);
        long claude = id("Claude");
        long aws = id("AWS");

        assertEquals(set(A, B, C, "smb://nas/other/liked-only.mkv"),
                mDb.findPaths(mContext, false, Collections.emptyList()));
        assertEquals(set(B, "smb://nas/other/liked-only.mkv"), mDb.findPaths(mContext, true, Collections.emptyList()));
        assertEquals(set(A), mDb.findPaths(mContext, false, Collections.singletonList(claude)));
        assertEquals(set(A, B), mDb.findPaths(mContext, false, Arrays.asList(claude, aws)));
        assertEquals(set(B), mDb.findPaths(mContext, true, Arrays.asList(claude, aws)));
        assertTrue(mDb.findPaths(mContext, true, Collections.singletonList(claude)).isEmpty());
    }

    @Test
    public void unknownCategoriesMatchNothing() {
        mDb.addToCategory(mContext, A, "Claude");
        assertTrue(mDb.findPaths(mContext, false, Collections.singletonList(12345L)).isEmpty());
    }

    private static final String GIT1 = "smb://nas/courses/59-Introduction_to_Git_GitHub.mkv";
    private static final String GIT2 = "smb://nas/courses/68-Git_GitHub_Setup.mkv";
    private static final String DIGITAL = "smb://nas/courses/Digital_Cameras.mkv";

    @Test
    public void filesNamedAfterACategoryAreAddedToIt() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        int added = CategoryAutoTagger.syncPaths(mContext, Arrays.asList(A, GIT1, GIT2, DIGITAL, B));
        assertEquals(2, added);
        assertEquals(set(A, GIT1, GIT2), mDb.findPaths(mContext, false, Collections.singletonList(git)));
        assertEquals(Collections.singletonList("Git"), names(mDb.getCategories(mContext, GIT1)));
        // again: nothing new
        assertEquals(0, CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2)));
    }

    @Test
    public void aCategoryTakenOffAVideoIsNotGivenBack() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2));

        mDb.removeFromCategory(mContext, GIT1, git);
        CategoryAutoTagger.syncVideo(mContext, GIT1);
        CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2));
        assertEquals(set(A, GIT2), mDb.findPaths(mContext, false, Collections.singletonList(git)));

        // ticking it again undoes that
        mDb.addToCategory(mContext, GIT1, "git");
        mDb.removeFromCategory(mContext, GIT2, git);
        mDb.addToCategory(mContext, GIT2, "Git");
        assertEquals(set(A, GIT1, GIT2), mDb.findPaths(mContext, false, Collections.singletonList(git)));
    }

    @Test
    public void aRemovedCategoryForgetsItsExclusions() {
        mDb.addToCategory(mContext, GIT1, "Git");
        mDb.removeFromCategory(mContext, GIT1, id("Git"));
        assertTrue(mDb.getAllCategories(mContext).isEmpty());

        // a new category of that name starts afresh: the old untick does not apply to it
        mDb.addToCategory(mContext, A, "Git");
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(GIT1));
        assertEquals(Collections.singletonList("Git"), names(mDb.getCategories(mContext, GIT1)));
    }

    @Test
    public void nameMatchesSkipCategoriesThatNoLongerExist() {
        assertEquals(0, mDb.addNameMatches(mContext, Collections.singletonMap(999L, Collections.singletonList(GIT1))));
        assertTrue(mDb.getCategories(mContext, GIT1).isEmpty());
        assertTrue(mDb.findPaths(mContext, false, Collections.emptyList()).isEmpty());
    }

    @Test
    public void videoCountsPerCategory() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, B, "Git");
        mDb.addToCategory(mContext, B, "AWS");
        assertEquals(Integer.valueOf(2), mDb.getVideoCounts(mContext).get(id("Git")));
        assertEquals(Integer.valueOf(1), mDb.getVideoCounts(mContext).get(id("AWS")));
    }

    @Test
    public void deletingACategoryRemovesItEverywhere() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, A, "AWS");
        CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2));
        long git = id("Git");
        long aws = id("AWS");
        mDb.removeFromCategory(mContext, GIT2, git); // leaves an exclusion behind

        mDb.deleteCategory(mContext, git);

        assertEquals(Collections.singletonList("AWS"), names(mDb.getAllCategories(mContext)));
        assertEquals(Collections.singletonList("AWS"), names(mDb.getCategories(mContext, A)));
        assertTrue(mDb.getCategories(mContext, GIT1).isEmpty());
        assertEquals(set(A), mDb.findPaths(mContext, false, Arrays.asList(git, aws)));
        assertTrue(mDb.getVideoCounts(mContext).get(git) == null);
        // the name rule stops with the category
        assertEquals(0, CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2)));
        // a new category of that name starts afresh, without the old untick
        mDb.addToCategory(mContext, B, "Git");
        CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2));
        assertEquals(set(B, GIT1, GIT2), mDb.findPaths(mContext, false, Collections.singletonList(id("Git"))));
    }

    @Test
    public void aVersion1DatabaseIsUpgraded() {
        mDb.close();
        mContext.deleteDatabase(VideoTagsDb.DATABASE_NAME);
        java.io.File file = mContext.getDatabasePath(VideoTagsDb.DATABASE_NAME);
        file.getParentFile().mkdirs();
        android.database.sqlite.SQLiteDatabase v1 = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null);
        v1.execSQL("CREATE TABLE likes (path TEXT PRIMARY KEY NOT NULL, liked_at INTEGER NOT NULL)");
        v1.execSQL("CREATE TABLE categories (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
        v1.execSQL("CREATE TABLE video_categories (path TEXT NOT NULL, category_id INTEGER NOT NULL, PRIMARY KEY (path, category_id))");
        v1.execSQL("CREATE INDEX video_categories_category ON video_categories (category_id)");
        v1.execSQL("INSERT INTO likes VALUES ('" + A + "', 1)");
        v1.execSQL("INSERT INTO categories (name) VALUES ('Git')");
        v1.execSQL("INSERT INTO video_categories VALUES ('" + GIT1 + "', 1), ('" + GIT2 + "', 1)");
        v1.setVersion(1);
        v1.close();

        assertTrue(mDb.isLiked(mContext, A));
        assertEquals(set(GIT1, GIT2), mDb.findPaths(mContext, false, Collections.singletonList(1L)));
        mDb.removeFromCategory(mContext, GIT1, 1L); // needs the new table
        CategoryAutoTagger.syncVideo(mContext, GIT1);
        assertEquals(set(GIT2), mDb.findPaths(mContext, false, Collections.singletonList(1L)));
    }

    @Test
    public void tagsSurviveReopeningTheDatabase() {
        mDb.setLiked(mContext, A, true);
        mDb.addToCategory(mContext, A, "Claude");
        mDb.close();
        assertTrue(mDb.isLiked(mContext, A));
        assertEquals(Collections.singletonList("Claude"), names(mDb.getCategories(mContext, A)));
    }
}
