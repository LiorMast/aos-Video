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
import android.database.sqlite.SQLiteDatabase;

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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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

    private static List<String> texts(List<VideoTagsDb.CategoryString> strings) {
        List<String> texts = new ArrayList<>();
        if (strings != null) for (VideoTagsDb.CategoryString string : strings) texts.add(string.text);
        return texts;
    }

    private Set<String> categoryNames(String path) {
        return new HashSet<>(names(mDb.getCategories(mContext, path)));
    }

    private Set<String> inCategory(long categoryId) {
        return mDb.findPaths(mContext, false, Collections.singletonList(categoryId));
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
    public void findPathsMatchesEveryChosenCategoryAndLikedOnlyNarrows() {
        String likedOnly = "smb://nas/other/liked-only.mkv";
        mDb.addToCategory(mContext, A, "Claude");
        mDb.addToCategory(mContext, B, "AWS");
        mDb.addToCategory(mContext, B, "Claude");
        mDb.addToCategory(mContext, C, "Movies");
        mDb.setLiked(mContext, B, true);
        mDb.setLiked(mContext, likedOnly, true);
        long claude = id("Claude");
        long aws = id("AWS");
        long movies = id("Movies");

        assertEquals(set(A, B, C, likedOnly), mDb.findPaths(mContext, false, Collections.emptyList()));
        assertEquals(set(B, likedOnly), mDb.findPaths(mContext, true, Collections.emptyList()));
        assertEquals(set(A, B), mDb.findPaths(mContext, false, Collections.singletonList(claude)));
        // B alone is in both
        assertEquals(set(B), mDb.findPaths(mContext, false, Arrays.asList(claude, aws)));
        assertEquals("a category chosen twice counts once", set(B), mDb.findPaths(mContext, false, Arrays.asList(aws, claude, aws)));
        assertTrue(mDb.findPaths(mContext, false, Arrays.asList(claude, movies)).isEmpty());
        assertEquals(set(B), mDb.findPaths(mContext, true, Arrays.asList(claude, aws)));
        mDb.setLiked(mContext, B, false);
        assertTrue(mDb.findPaths(mContext, true, Arrays.asList(claude, aws)).isEmpty());
        assertTrue(mDb.findPaths(mContext, true, Collections.singletonList(movies)).isEmpty());
        assertTrue("an unknown category matches nothing", mDb.findPaths(mContext, false, Arrays.asList(claude, 12345L)).isEmpty());
    }

    @Test
    public void categorizedPathsAreTheVideosInACategory() {
        assertTrue(mDb.findCategorizedPaths(mContext).isEmpty());
        mDb.addToCategory(mContext, A, "Claude");
        mDb.addToCategory(mContext, A, "AWS");
        mDb.addToCategory(mContext, B, "AWS");
        mDb.setLiked(mContext, C, true); // liked, in no category
        assertEquals(set(A, B), mDb.findCategorizedPaths(mContext));

        mDb.removeFromCategory(mContext, B, id("AWS"));
        assertEquals(set(A), mDb.findCategorizedPaths(mContext));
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
    public void otherFormsOfTheNameAreAddedToo() {
        String courses = "smb://nas/courses/Courses_Intro.mkv";
        mDb.addToCategory(mContext, A, "Course");
        assertEquals(1, CategoryAutoTagger.syncPaths(mContext, Arrays.asList(courses, DIGITAL)));
        assertEquals(set(A, courses), mDb.findPaths(mContext, false, Collections.singletonList(id("Course"))));
    }

    private static final String GITHUB = "smb://nas/courses/GitHub_Actions.mkv";

    @Test
    public void attachedStringsTagTheFilesContainingThem() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        assertTrue(mDb.addString(mContext, git, " hub "));
        assertFalse(mDb.addString(mContext, git, "HUB")); // already there
        assertFalse(mDb.addString(mContext, git, " _-. ")); // blank
        assertFalse(mDb.addString(mContext, 999L, "lab")); // no such category
        assertEquals(Collections.singletonList("hub"), texts(mDb.getStrings(mContext).get(git)));

        // GIT1 and GIT2 by the name, GITHUB by the string (inside a word), DIGITAL by nothing
        assertEquals(3, CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2, GITHUB, DIGITAL)));
        assertEquals(set(A, GIT1, GIT2, GITHUB), mDb.findPaths(mContext, false, Collections.singletonList(git)));

        // a video the user took the category off stays out
        mDb.removeFromCategory(mContext, GITHUB, git);
        assertEquals(0, CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(GITHUB)));
        assertFalse(mDb.findPaths(mContext, false, Collections.singletonList(git)).contains(GITHUB));
    }

    @Test
    public void removingAStringTakesBackOnlyWhatItGave() {
        String hubOnly = "smb://nas/courses/hub_tour.mkv";
        String byHand = "smb://nas/courses/my_hub.mkv";
        String bothStrings = "smb://nas/courses/hub_and_lab.mkv";
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        mDb.addToCategory(mContext, byHand, "Git");
        mDb.addString(mContext, git, "hub");
        mDb.addString(mContext, git, "lab");
        // GIT1: the name and "hub"; hubOnly: "hub"; bothStrings: "hub" and "lab"
        assertEquals(3, CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, hubOnly, byHand, bothStrings)));

        assertEquals(1, CategoryAutoTagger.removeString(mContext, git, "HUB"));
        assertEquals(set(A, GIT1, byHand, bothStrings), mDb.findPaths(mContext, false, Collections.singletonList(git)));
        assertEquals(Collections.singletonList("lab"), texts(mDb.getStrings(mContext).get(git)));

        // not the user's untick: attaching the string again brings the video back
        mDb.addString(mContext, git, "hub");
        assertEquals(1, CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(hubOnly)));
    }

    @Test
    public void aVideoTickedByHandKeepsTheCategoryWhenTheStringGoes() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        mDb.addString(mContext, git, "hub");
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(GITHUB));
        mDb.addToCategory(mContext, GITHUB, "git"); // the user picks it as well

        assertEquals(0, CategoryAutoTagger.removeString(mContext, git, "hub"));
        assertEquals(set(A, GITHUB), mDb.findPaths(mContext, false, Collections.singletonList(git)));
    }

    @Test
    public void aCategoryLeftWithoutVideosByAStringIsRemoved() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        mDb.addString(mContext, git, "hub");
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(GITHUB));
        mDb.removeFromCategory(mContext, A, git); // GITHUB is left, by the string only
        assertEquals(Collections.singletonList("Git"), names(mDb.getAllCategories(mContext)));

        assertEquals(1, CategoryAutoTagger.removeString(mContext, git, "hub"));
        assertTrue(mDb.getAllCategories(mContext).isEmpty());
        assertTrue(mDb.getStrings(mContext).isEmpty());
        assertEquals(0, CategoryAutoTagger.removeString(mContext, git, "hub")); // the category is gone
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
        mDb.addString(mContext, git, "hub");

        mDb.deleteCategory(mContext, git);

        assertTrue(mDb.getStrings(mContext).isEmpty());
        assertEquals(Collections.singletonList("AWS"), names(mDb.getAllCategories(mContext)));
        assertEquals(Collections.singletonList("AWS"), names(mDb.getCategories(mContext, A)));
        assertTrue(mDb.getCategories(mContext, GIT1).isEmpty());
        assertEquals(set(A), mDb.findPaths(mContext, false, Collections.singletonList(aws)));
        assertTrue("a deleted category in the filter matches nothing",
                mDb.findPaths(mContext, false, Arrays.asList(git, aws)).isEmpty());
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
    public void aVersion2DatabaseIsUpgraded() {
        mDb.close();
        mContext.deleteDatabase(VideoTagsDb.DATABASE_NAME);
        java.io.File file = mContext.getDatabasePath(VideoTagsDb.DATABASE_NAME);
        file.getParentFile().mkdirs();
        android.database.sqlite.SQLiteDatabase v2 = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null);
        v2.execSQL("CREATE TABLE likes (path TEXT PRIMARY KEY NOT NULL, liked_at INTEGER NOT NULL)");
        v2.execSQL("CREATE TABLE categories (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
        v2.execSQL("CREATE TABLE video_categories (path TEXT NOT NULL, category_id INTEGER NOT NULL, PRIMARY KEY (path, category_id))");
        v2.execSQL("CREATE INDEX video_categories_category ON video_categories (category_id)");
        v2.execSQL("CREATE TABLE video_category_exclusions (path TEXT NOT NULL, category_id INTEGER NOT NULL, PRIMARY KEY (path, category_id))");
        v2.execSQL("INSERT INTO categories (name) VALUES ('Git')");
        // GIT1 by the name rule of version 2, A by hand: no telling them apart
        v2.execSQL("INSERT INTO video_categories VALUES ('" + GIT1 + "', 1), ('" + A + "', 1)");
        v2.execSQL("INSERT INTO video_category_exclusions VALUES ('" + GIT2 + "', 1)");
        v2.setVersion(2);
        v2.close();

        assertEquals(set(GIT1, A), mDb.findPaths(mContext, false, Collections.singletonList(1L)));
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(GIT2));
        assertEquals(set(GIT1, A), mDb.findPaths(mContext, false, Collections.singletonList(1L)));
        // the tags of version 2 count as the user's: a string going leaves them
        assertTrue(mDb.addString(mContext, 1L, "zzz"));
        assertEquals(0, CategoryAutoTagger.removeString(mContext, 1L, "zzz"));
        assertEquals(set(GIT1, A), mDb.findPaths(mContext, false, Collections.singletonList(1L)));
        assertTrue(mDb.getStrings(mContext).isEmpty());
    }

    private static List<String> libraryNames(List<VideoTagsDb.Library> libraries) {
        List<String> names = new ArrayList<>();
        for (VideoTagsDb.Library library : libraries) names.add(library.name);
        return names;
    }

    @Test
    public void librariesAreSortedByNameAndTheirNamesAreUniqueWithoutCase() {
        assertTrue(mDb.getLibraries(mContext).isEmpty());
        assertNotNull(mDb.createLibrary(mContext, "  Movies "));
        assertNotNull(mDb.createLibrary(mContext, "Courses"));
        assertNull("the same name in another case", mDb.createLibrary(mContext, "movies"));
        assertNull("blank", mDb.createLibrary(mContext, "   "));
        assertNull("null", mDb.createLibrary(mContext, null));
        assertEquals(Arrays.asList("Courses", "Movies"), libraryNames(mDb.getLibraries(mContext)));
    }

    @Test
    public void aLibraryCanBeLookedUpAndRenamed() {
        VideoTagsDb.Library movies = mDb.createLibrary(mContext, "Movies");
        VideoTagsDb.Library courses = mDb.createLibrary(mContext, "Courses");
        assertEquals("Movies", mDb.getLibrary(mContext, movies.id).name);
        assertNull(mDb.getLibrary(mContext, 12345));

        assertTrue(mDb.renameLibrary(mContext, movies.id, " Films "));
        assertEquals("Films", mDb.getLibrary(mContext, movies.id).name);
        assertTrue("only the case changes", mDb.renameLibrary(mContext, movies.id, "FILMS"));
        assertEquals("FILMS", mDb.getLibrary(mContext, movies.id).name);
        assertFalse("the name of another library", mDb.renameLibrary(mContext, movies.id, "courses"));
        assertFalse("blank", mDb.renameLibrary(mContext, movies.id, " "));
        assertFalse("no such library", mDb.renameLibrary(mContext, 12345, "Other"));
        assertEquals("Courses", mDb.getLibrary(mContext, courses.id).name);
    }

    @Test
    public void locationsAreKeptInTheOrderTheyWereAdded() {
        VideoTagsDb.Library library = mDb.createLibrary(mContext, "Movies");
        assertTrue(mDb.addLocation(mContext, library.id, "smb://nas/movies"));
        assertTrue(mDb.addLocation(mContext, library.id, "/storage/emulated/0/Movies"));
        assertTrue(mDb.addLocation(mContext, library.id, "sftp://box/videos"));
        assertEquals(Arrays.asList("smb://nas/movies", "/storage/emulated/0/Movies", "sftp://box/videos"),
                mDb.getLocations(mContext, library.id));
    }

    @Test
    public void locationsAreStoredTheWayTheMediaLibraryWritesPaths() {
        VideoTagsDb.Library library = mDb.createLibrary(mContext, "Movies");
        assertTrue(mDb.addLocation(mContext, library.id, "smb://user:secret@nas/movies/"));
        assertTrue(mDb.addLocation(mContext, library.id, "file:///storage/emulated/0/Movies/"));
        assertEquals(Arrays.asList("smb://nas/movies", "/storage/emulated/0/Movies"),
                mDb.getLocations(mContext, library.id));
    }

    @Test
    public void aLocationIsAddedOnceAndBlankOnesNotAtAll() {
        VideoTagsDb.Library library = mDb.createLibrary(mContext, "Movies");
        assertTrue(mDb.addLocation(mContext, library.id, "smb://nas/movies"));
        assertFalse("again", mDb.addLocation(mContext, library.id, "smb://nas/movies"));
        assertFalse("the same one, written another way", mDb.addLocation(mContext, library.id, "smb://me:pw@nas/movies/"));
        assertFalse("blank", mDb.addLocation(mContext, library.id, "  "));
        assertFalse("no such library", mDb.addLocation(mContext, 12345, "smb://nas/other"));
        assertEquals(Collections.singletonList("smb://nas/movies"), mDb.getLocations(mContext, library.id));
    }

    @Test
    public void twoLibrariesCanShareALocation() {
        VideoTagsDb.Library movies = mDb.createLibrary(mContext, "Movies");
        VideoTagsDb.Library family = mDb.createLibrary(mContext, "Family");
        assertTrue(mDb.addLocation(mContext, movies.id, "smb://nas/video"));
        assertTrue(mDb.addLocation(mContext, family.id, "smb://nas/video"));
        mDb.removeLocation(mContext, movies.id, "smb://nas/video");
        assertTrue(mDb.getLocations(mContext, movies.id).isEmpty());
        assertEquals(Collections.singletonList("smb://nas/video"), mDb.getLocations(mContext, family.id));
    }

    @Test
    public void locationCountsPerLibrary() {
        VideoTagsDb.Library movies = mDb.createLibrary(mContext, "Movies");
        VideoTagsDb.Library empty = mDb.createLibrary(mContext, "Empty");
        mDb.addLocation(mContext, movies.id, "smb://nas/a");
        mDb.addLocation(mContext, movies.id, "smb://nas/b");
        java.util.Map<Long, Integer> counts = mDb.getLocationCounts(mContext);
        assertEquals(Integer.valueOf(2), counts.get(movies.id));
        assertNull("a library without location is absent", counts.get(empty.id));
    }

    @Test
    public void deletingALibraryDeletesItsLocationsOnly() {
        VideoTagsDb.Library movies = mDb.createLibrary(mContext, "Movies");
        VideoTagsDb.Library family = mDb.createLibrary(mContext, "Family");
        mDb.addLocation(mContext, movies.id, "smb://nas/a");
        mDb.addLocation(mContext, family.id, "smb://nas/b");
        mDb.setLiked(mContext, A, true);

        mDb.deleteLibrary(mContext, movies.id);

        assertNull(mDb.getLibrary(mContext, movies.id));
        assertTrue(mDb.getLocations(mContext, movies.id).isEmpty());
        assertEquals(Collections.singletonList("Family"), libraryNames(mDb.getLibraries(mContext)));
        assertEquals(Collections.singletonList("smb://nas/b"), mDb.getLocations(mContext, family.id));
        assertTrue("the likes and categories are not the library's", mDb.isLiked(mContext, A));
        // its name is free again, and its locations do not come back with a new library
        VideoTagsDb.Library again = mDb.createLibrary(mContext, "Movies");
        assertNotNull(again);
        assertTrue(mDb.getLocations(mContext, again.id).isEmpty());
    }

    @Test
    public void aVersion3DatabaseIsUpgradedAndKeepsItsTags() {
        mDb.close();
        mContext.deleteDatabase(VideoTagsDb.DATABASE_NAME);
        java.io.File file = mContext.getDatabasePath(VideoTagsDb.DATABASE_NAME);
        file.getParentFile().mkdirs();
        android.database.sqlite.SQLiteDatabase v3 = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null);
        v3.execSQL("CREATE TABLE likes (path TEXT PRIMARY KEY NOT NULL, liked_at INTEGER NOT NULL)");
        v3.execSQL("CREATE TABLE categories (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
        v3.execSQL("CREATE TABLE video_categories (path TEXT NOT NULL, category_id INTEGER NOT NULL, by_rule INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (path, category_id))");
        v3.execSQL("CREATE INDEX video_categories_category ON video_categories (category_id)");
        v3.execSQL("CREATE TABLE video_category_exclusions (path TEXT NOT NULL, category_id INTEGER NOT NULL, PRIMARY KEY (path, category_id))");
        v3.execSQL("CREATE TABLE category_strings (category_id INTEGER NOT NULL, string TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (category_id, string))");
        v3.execSQL("INSERT INTO likes VALUES ('" + A + "', 1)");
        v3.execSQL("INSERT INTO categories (name) VALUES ('Git')");
        v3.execSQL("INSERT INTO video_categories (path, category_id) VALUES ('" + GIT1 + "', 1)");
        v3.execSQL("INSERT INTO category_strings VALUES (1, 'tutorial')");
        v3.setVersion(3);
        v3.close();

        assertTrue(mDb.getLibraries(mContext).isEmpty());
        VideoTagsDb.Library library = mDb.createLibrary(mContext, "Movies");
        assertTrue(mDb.addLocation(mContext, library.id, "smb://nas/movies"));
        assertEquals(Collections.singletonList("smb://nas/movies"), mDb.getLocations(mContext, library.id));
        // what the version had is untouched
        assertTrue(mDb.isLiked(mContext, A));
        assertEquals(set(GIT1), mDb.findPaths(mContext, false, Collections.singletonList(1L)));
        assertEquals(Collections.singletonList("tutorial"), texts(mDb.getStrings(mContext).get(1L)));
    }

    @Test
    public void librariesSurviveReopeningTheDatabase() {
        VideoTagsDb.Library library = mDb.createLibrary(mContext, "Movies");
        mDb.addLocation(mContext, library.id, "smb://nas/movies");
        mDb.close();
        assertEquals(Collections.singletonList("Movies"), libraryNames(mDb.getLibraries(mContext)));
        assertEquals(Collections.singletonList("smb://nas/movies"), mDb.getLocations(mContext, library.id));
    }

    @Test
    public void tagsSurviveReopeningTheDatabase() {
        mDb.setLiked(mContext, A, true);
        mDb.addToCategory(mContext, A, "Claude");
        mDb.close();
        assertTrue(mDb.isLiked(mContext, A));
        assertEquals(Collections.singletonList("Claude"), names(mDb.getCategories(mContext, A)));
    }

    @Test
    public void aCategoryHasNoPlayerUntilOneIsChosen() {
        mDb.addToCategory(mContext, A, "Lessons");
        assertNull(mDb.getPlayer(mContext, id("Lessons")));
        assertTrue(mDb.getPlayers(mContext, A).isEmpty());
    }

    @Test
    public void aVideoGetsThePlayersOfItsCategories() {
        mDb.addToCategory(mContext, A, "Lessons");
        mDb.addToCategory(mContext, A, "Films");
        mDb.addToCategory(mContext, A, "Kids");
        mDb.addToCategory(mContext, B, "Kids");
        mDb.setPlayer(mContext, id("Lessons"), "org.videolan.vlc");
        mDb.setPlayer(mContext, id("Films"), CategoryPlayers.NOVA);
        assertEquals(set("org.videolan.vlc", CategoryPlayers.NOVA), new HashSet<>(mDb.getPlayers(mContext, A)));
        assertTrue(mDb.getPlayers(mContext, B).isEmpty());
        mDb.setPlayer(mContext, id("Lessons"), null);
        assertEquals(Collections.singletonList(CategoryPlayers.NOVA), mDb.getPlayers(mContext, A));
    }

    @Test
    public void thePlayerGoesWithTheCategory() {
        mDb.addToCategory(mContext, A, "Lessons");
        long lessons = id("Lessons");
        mDb.setPlayer(mContext, lessons, "org.videolan.vlc");
        mDb.close();
        assertEquals("org.videolan.vlc", mDb.getPlayer(mContext, lessons));
        mDb.deleteCategory(mContext, lessons);
        assertTrue(mDb.getPlayers(mContext, A).isEmpty());
    }

    private static final String D = "smb://nas/courses/d.mkv";
    private static final String E = "smb://nas/courses/e.mkv";

    @Test
    public void aOneWayLinkAddsTheLinkedCategoryToTheVideosAddedAndAlreadyThere() {
        mDb.addToCategory(mContext, A, "Anime");
        mDb.addToCategory(mContext, B, "Japanese");
        long anime = id("Anime");
        long japanese = id("Japanese");

        assertEquals("A, already in Anime", 1, mDb.link(mContext, anime, japanese, false));
        assertEquals(set(A, B), inCategory(japanese));
        assertEquals(Collections.singletonMap(anime, Collections.singleton(japanese)), mDb.getLinks(mContext));

        mDb.addToCategory(mContext, C, "anime");
        assertEquals(new HashSet<>(Arrays.asList("Anime", "Japanese")), categoryNames(C));
        // one way: adding Japanese doesn't add Anime
        mDb.addToCategory(mContext, D, "Japanese");
        assertEquals(Collections.singleton("Japanese"), categoryNames(D));
        // the videos stay in their categories, and removing one doesn't remove the other
        mDb.removeFromCategory(mContext, C, anime);
        assertEquals(Collections.singleton("Japanese"), categoryNames(C));
    }

    @Test
    public void aTwoWayLinkAddsBothWays() {
        mDb.addToCategory(mContext, A, "Anime");
        mDb.addToCategory(mContext, B, "Japanese");
        long anime = id("Anime");
        long japanese = id("Japanese");

        assertEquals("A gets Japanese and B Anime", 2, mDb.link(mContext, anime, japanese, true));
        mDb.addToCategory(mContext, D, "Japanese");
        assertEquals(new HashSet<>(Arrays.asList("Anime", "Japanese")), categoryNames(D));

        mDb.setTwoWay(mContext, anime, japanese, false);
        assertEquals(Collections.singletonMap(anime, Collections.singleton(japanese)), mDb.getLinks(mContext));
        mDb.addToCategory(mContext, C, "Japanese");
        assertEquals(Collections.singleton("Japanese"), categoryNames(C));

        // two-way again: C, in Japanese, gets Anime
        assertEquals(1, mDb.setTwoWay(mContext, anime, japanese, true));
        assertEquals(new HashSet<>(Arrays.asList("Anime", "Japanese")), categoryNames(C));

        mDb.unlink(mContext, japanese, anime);
        assertTrue(mDb.getLinks(mContext).isEmpty());
        mDb.addToCategory(mContext, E, "Anime");
        assertEquals(Collections.singleton("Anime"), categoryNames(E));
    }

    @Test
    public void linksAreFollowedOnAndACycleEnds() {
        mDb.addToCategory(mContext, A, "X");
        mDb.addToCategory(mContext, B, "Y");
        mDb.addToCategory(mContext, C, "Z");
        long x = id("X");
        long y = id("Y");
        long z = id("Z");

        assertEquals(1, mDb.link(mContext, x, y, false)); // A gets Y
        assertEquals(2, mDb.link(mContext, y, z, false)); // A and B get Z
        // B and C get X, then C gets Y through X
        assertEquals(3, mDb.link(mContext, z, x, false));
        Set<String> all = new HashSet<>(Arrays.asList("X", "Y", "Z"));
        assertEquals(all, categoryNames(A));
        assertEquals(all, categoryNames(B));
        assertEquals(all, categoryNames(C));
        mDb.addToCategory(mContext, D, "Y");
        assertEquals(all, categoryNames(D));
    }

    @Test
    public void linkingRefusesOneCategoryAndMissingOnes() {
        mDb.addToCategory(mContext, A, "X");
        long x = id("X");
        assertEquals(-1, mDb.link(mContext, x, x, false));
        assertEquals(-1, mDb.link(mContext, x, 999L, true));
        assertTrue(mDb.getLinks(mContext).isEmpty());
    }

    @Test
    public void aLinkedCategoryTakenOffAVideoComesBackOnlyWhenTheUserAddsTheOtherOne() {
        mDb.addToCategory(mContext, A, "Anime");
        mDb.addToCategory(mContext, C, "Anime");
        mDb.addToCategory(mContext, B, "Japanese");
        long anime = id("Anime");
        long japanese = id("Japanese");
        mDb.link(mContext, anime, japanese, false);

        mDb.removeFromCategory(mContext, A, japanese);
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(A));
        assertEquals("the links keep the user's untick", Collections.singleton("Anime"), categoryNames(A));
        assertEquals(0, mDb.setTwoWay(mContext, anime, japanese, false));

        // adding Anime again adds Japanese, untick or not
        mDb.removeFromCategory(mContext, A, anime);
        mDb.addToCategory(mContext, A, "Anime");
        assertEquals(new HashSet<>(Arrays.asList("Anime", "Japanese")), categoryNames(A));
    }

    @Test
    public void aFileNameRuleBringsTheLinkedCategoriesWhichStayWhenTheStringGoes() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, B, "Code");
        long git = id("Git");
        long code = id("Code");
        mDb.link(mContext, git, code, false);
        mDb.addString(mContext, git, "hub");

        assertEquals("counts the rule's videos, not the links'", 1,
                CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(GITHUB)));
        assertEquals(new HashSet<>(Arrays.asList("Git", "Code")), categoryNames(GITHUB));

        assertEquals(1, CategoryAutoTagger.removeString(mContext, git, "hub"));
        assertEquals(Collections.singleton("Code"), categoryNames(GITHUB));
    }

    @Test
    public void aCategoryARuleGaveAndALinkGivesTooIsKept() {
        mDb.addToCategory(mContext, GITHUB, "Anime");
        mDb.addToCategory(mContext, A, "Japanese");
        long anime = id("Anime");
        long japanese = id("Japanese");
        mDb.addString(mContext, japanese, "hub");
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(GITHUB)); // by the string
        mDb.link(mContext, anime, japanese, false); // and now by the link

        assertEquals(0, CategoryAutoTagger.removeString(mContext, japanese, "hub"));
        assertEquals(set(A, GITHUB), inCategory(japanese));
    }

    @Test
    public void linksGoWithTheirCategories() {
        mDb.addToCategory(mContext, A, "X");
        mDb.addToCategory(mContext, B, "Y");
        mDb.addToCategory(mContext, C, "Z");
        long x = id("X");
        long y = id("Y");
        long z = id("Z");
        mDb.link(mContext, x, y, true);
        mDb.link(mContext, y, z, false);

        mDb.deleteCategory(mContext, z);
        assertEquals(new HashSet<>(Arrays.asList(x, y)), mDb.getLinks(mContext).keySet());
        // a new category of that name is not linked
        mDb.addToCategory(mContext, D, "Z");
        mDb.addToCategory(mContext, E, "Y");
        assertEquals(new HashSet<>(Arrays.asList("X", "Y")), categoryNames(E));

        // Y goes with its last videos (A and B had it, E has it), taking its links
        mDb.removeFromCategory(mContext, A, y);
        mDb.removeFromCategory(mContext, B, y);
        mDb.removeFromCategory(mContext, E, y);
        assertTrue(mDb.getLinks(mContext).isEmpty());
    }

    @Test
    public void aCategoryCanBeRenamed() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, B, "Movies");
        long git = id("Git");
        assertFalse("another category's name", mDb.renameCategory(mContext, git, "movies"));
        assertFalse("blank", mDb.renameCategory(mContext, git, "  "));
        assertFalse("no such category", mDb.renameCategory(mContext, 999L, "Films"));
        assertTrue("its own name in another case", mDb.renameCategory(mContext, git, "GIT"));
        assertTrue(mDb.renameCategory(mContext, git, " Code "));
        assertEquals(new HashSet<>(Arrays.asList("Code", "Movies")), new HashSet<>(names(mDb.getAllCategories(mContext))));
        assertEquals(git, id("Code"));
        assertEquals(Collections.singletonList("Code"), names(mDb.getCategories(mContext, A)));
    }

    @Test
    public void renamingKeepsTheVideosAndAddsTheNewNamesMatches() {
        String courses = "smb://nas/courses/Courses_Intro.mkv";
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2)); // by the name

        assertEquals(1, CategoryAutoTagger.renameCategory(mContext, git, "Course", Arrays.asList(GIT1, GIT2, courses, DIGITAL)));
        assertEquals(set(A, GIT1, GIT2, courses), inCategory(git));
        // the videos of the old name are kept as the user's: a string going doesn't take them
        mDb.addString(mContext, git, "zzz");
        assertEquals(0, CategoryAutoTagger.removeString(mContext, git, "zzz"));
        assertEquals(set(A, GIT1, GIT2, courses), inCategory(git));

        assertEquals(-1, CategoryAutoTagger.renameCategory(mContext, git, " ", Collections.emptyList()));
    }

    private static final String S01 = "smb://nas/tv/Show.S01E02.mkv";
    private static final String S04 = "smb://nas/tv/Show.S04E01.mkv";
    private static final String INTRO = "smb://nas/tv/Show_Intro.mkv";

    @Test
    public void regularExpressionsTagTheFilesTheyMatch() {
        mDb.addToCategory(mContext, A, "Early seasons");
        long early = id("Early seasons");
        assertTrue(mDb.addString(mContext, early, " s0[1-3]e\\d\\d ", true, false));
        assertFalse("already there, without case", mDb.addString(mContext, early, "S0[1-3]E\\d\\d", true, false));
        assertFalse("invalid", mDb.addString(mContext, early, "s0[1-", true, false));
        assertFalse("blank", mDb.addString(mContext, early, "  ", true, false));
        List<VideoTagsDb.CategoryString> strings = mDb.getStrings(mContext).get(early);
        assertEquals(Collections.singletonList("s0[1-3]e\\d\\d"), texts(strings));
        assertTrue(strings.get(0).regex);
        assertFalse(strings.get(0).exclude);

        assertEquals(1, CategoryAutoTagger.syncPaths(mContext, Arrays.asList(S01, S04, INTRO)));
        assertEquals(set(A, S01), inCategory(early));

        // a regular expression is not folded: its dot is any character, where a plain string's is a separator
        mDb.addToCategory(mContext, B, "Regex");
        mDb.addToCategory(mContext, C, "Plain");
        assertTrue(mDb.addString(mContext, id("Regex"), "s0.e01", true, false));
        assertTrue(mDb.addString(mContext, id("Plain"), "s0.e01", false, false));
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(S04));
        assertEquals(new HashSet<>(Arrays.asList("Regex")), categoryNames(S04));
    }

    @Test
    public void exceptStringsKeepTheCategoryOffTheFilesWithThem() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        assertTrue(mDb.addString(mContext, git, "hub"));
        assertTrue(mDb.addString(mContext, git, "setup", false, true));
        assertFalse("a text is attached once, giving or keeping off", mDb.addString(mContext, git, "HUB", false, true));
        assertEquals(Arrays.asList("hub", "setup"), texts(mDb.getStrings(mContext).get(git)));
        assertTrue(mDb.getStrings(mContext).get(git).get(1).exclude);

        // GIT1 by the name, GITHUB by the string; GIT2 has both, and "Setup" too
        assertEquals(2, CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2, GITHUB)));
        assertEquals(set(A, GIT1, GITHUB), inCategory(git));

        // a regular expression keeps it off too
        CategoryAutoTagger.Change change = CategoryAutoTagger.attachString(mContext, git, "^github", true, true,
                Collections.emptyList());
        assertEquals(0, change.got);
        assertEquals(1, change.lost);
        assertEquals(set(A, GIT1), inCategory(git));
        assertNull("already attached", CategoryAutoTagger.attachString(mContext, git, "^GitHub", true, false,
                Collections.emptyList()));
    }

    @Test
    public void anExceptStringTakesBackOnlyWhatARuleGaveAndGivesItBackWhenItGoes() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        CategoryAutoTagger.syncPaths(mContext, Arrays.asList(GIT1, GIT2)); // by the name
        mDb.addToCategory(mContext, GIT2, "Git"); // ticked by hand as well

        CategoryAutoTagger.Change change = CategoryAutoTagger.attachString(mContext, git, "github", false, true,
                Collections.emptyList());
        assertEquals(0, change.got);
        assertEquals("GIT1, by the name only", 1, change.lost);
        assertEquals(set(A, GIT2), inCategory(git));

        CategoryAutoTagger.Change back = CategoryAutoTagger.detachString(mContext, git, "GitHub", Arrays.asList(GIT1, GIT2));
        assertEquals(1, back.got);
        assertEquals(0, back.lost);
        assertEquals(set(A, GIT1, GIT2), inCategory(git));
        assertTrue(mDb.getStrings(mContext).isEmpty());
    }

    @Test
    public void aLinkStillAddsACategoryItsExceptStringsKeepOff() {
        String dubbed = "smb://nas/anime/Show_dub.mkv";
        mDb.addToCategory(mContext, A, "Anime");
        mDb.addToCategory(mContext, B, "Japanese");
        long anime = id("Anime");
        long japanese = id("Japanese");
        mDb.addString(mContext, japanese, "dub", false, true);
        mDb.link(mContext, anime, japanese, false);

        mDb.addToCategory(mContext, dubbed, "Anime");
        assertEquals(new HashSet<>(Arrays.asList("Anime", "Japanese")), categoryNames(dubbed));
        // and through a rule of the category linked from
        mDb.addString(mContext, anime, "show");
        String other = "smb://nas/anime/Other_Show_dub.mkv";
        CategoryAutoTagger.syncPaths(mContext, Collections.singletonList(other));
        assertEquals(new HashSet<>(Arrays.asList("Anime", "Japanese")), categoryNames(other));
    }

    @Test
    public void renamingFollowsTheExceptStrings() {
        mDb.addToCategory(mContext, A, "Git");
        long git = id("Git");
        mDb.addString(mContext, git, "setup", false, true);
        // GIT1 and GITHUB have the new name; GIT2 too, but also "Setup"
        assertEquals(2, CategoryAutoTagger.renameCategory(mContext, git, "GitHub", Arrays.asList(GIT1, GIT2, GITHUB)));
        assertEquals(set(A, GIT1, GITHUB), inCategory(git));
    }

    @Test
    public void aVersion5DatabaseIsUpgraded() {
        mDb.close();
        mContext.deleteDatabase(VideoTagsDb.DATABASE_NAME);
        java.io.File file = mContext.getDatabasePath(VideoTagsDb.DATABASE_NAME);
        file.getParentFile().mkdirs();
        android.database.sqlite.SQLiteDatabase v5 = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null);
        v5.execSQL("CREATE TABLE likes (path TEXT PRIMARY KEY NOT NULL, liked_at INTEGER NOT NULL)");
        v5.execSQL("CREATE TABLE categories (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE, player TEXT)");
        v5.execSQL("CREATE TABLE video_categories (path TEXT NOT NULL, category_id INTEGER NOT NULL, by_rule INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (path, category_id))");
        v5.execSQL("CREATE INDEX video_categories_category ON video_categories (category_id)");
        v5.execSQL("CREATE TABLE video_category_exclusions (path TEXT NOT NULL, category_id INTEGER NOT NULL, PRIMARY KEY (path, category_id))");
        v5.execSQL("CREATE TABLE category_strings (category_id INTEGER NOT NULL, string TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (category_id, string))");
        v5.execSQL("CREATE TABLE libraries (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
        v5.execSQL("CREATE TABLE library_locations (library_id INTEGER NOT NULL, location TEXT NOT NULL, PRIMARY KEY (library_id, location))");
        v5.execSQL("INSERT INTO likes VALUES ('" + A + "', 1)");
        v5.execSQL("INSERT INTO categories (name, player) VALUES ('Git', 'nova')");
        v5.execSQL("INSERT INTO video_categories (path, category_id, by_rule) VALUES ('" + GIT1 + "', 1, 1)");
        v5.execSQL("INSERT INTO category_strings VALUES (1, 'tutorial')");
        v5.execSQL("INSERT INTO libraries (name) VALUES ('Movies')");
        v5.setVersion(5);
        v5.close();

        // what the version had is untouched, and its strings are plain ones giving the category
        assertTrue(mDb.isLiked(mContext, A));
        assertEquals(set(GIT1), inCategory(1L));
        assertEquals("nova", mDb.getPlayer(mContext, 1L));
        assertEquals(Collections.singletonList("Movies"), libraryNames(mDb.getLibraries(mContext)));
        VideoTagsDb.CategoryString tutorial = mDb.getStrings(mContext).get(1L).get(0);
        assertEquals("tutorial", tutorial.text);
        assertFalse(tutorial.regex);
        assertFalse(tutorial.exclude);
        // the links and the new kinds of strings work
        assertTrue(mDb.getLinks(mContext).isEmpty());
        assertTrue(mDb.addString(mContext, 1L, "^intro", true, true));
        mDb.addToCategory(mContext, B, "Code");
        assertEquals(1, mDb.link(mContext, 1L, id("Code"), false));
        assertEquals(new HashSet<>(Arrays.asList("Git", "Code")), categoryNames(GIT1));
    }

    @Test
    public void severalVideosAreAddedToACategoryTogether() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, C, "Code");
        mDb.link(mContext, id("Git"), id("Code"), false);
        // a rule had given it to B, and the user had taken it off C
        mDb.addNameMatches(mContext, Collections.singletonMap(id("Git"), Collections.singletonList(B)));
        mDb.addToCategory(mContext, C, "Git");
        mDb.removeFromCategory(mContext, C, id("Git"));

        VideoTagsDb.Category git = mDb.addToCategory(mContext, Arrays.asList(A, B, C), " git ");
        assertEquals("the category there is, whatever the case", id("Git"), git.id);
        assertEquals(set(A, B, C), inCategory(git.id));
        assertEquals("the linked category comes with it", set(A, B, C), inCategory(id("Code")));
        assertTrue("the rule's tag is the user's now", mDb.getRulePaths(mContext, git.id).isEmpty());
        mDb.addNameMatches(mContext, Collections.singletonMap(git.id, Collections.singletonList(C)));
        assertTrue("the untick is forgotten", inCategory(git.id).contains(C));

        assertNull("no name", mDb.addToCategory(mContext, Arrays.asList(A, B), "  "));
        assertNull("no category without videos", mDb.addToCategory(mContext, Collections.<String>emptyList(), "New"));
        assertFalse(names(mDb.getAllCategories(mContext)).contains("New"));
    }

    @Test
    public void severalVideosAreTakenOutOfACategoryTogether() {
        mDb.addToCategory(mContext, Arrays.asList(A, B, C), "Git");
        long git = id("Git");
        mDb.removeFromCategory(mContext, Arrays.asList(A, B), git);
        assertEquals(set(C), inCategory(git));
        mDb.addNameMatches(mContext, Collections.singletonMap(git, Arrays.asList(A, B)));
        assertEquals("a rule does not give it back", set(C), inCategory(git));

        mDb.removeFromCategory(mContext, Collections.singletonList(C), git);
        assertTrue("the category goes with its last video", mDb.getAllCategories(mContext).isEmpty());
    }

    @Test
    public void videoCountsAmongSomeVideos() {
        mDb.addToCategory(mContext, Arrays.asList(A, B), "Git");
        mDb.addToCategory(mContext, C, "Code");
        java.util.Map<Long, Integer> counts = mDb.getVideoCounts(mContext, Arrays.asList(B, C));
        assertEquals(Integer.valueOf(1), counts.get(id("Git")));
        assertEquals(Integer.valueOf(1), counts.get(id("Code")));
        assertNull("none of them is in it", mDb.getVideoCounts(mContext, Collections.singletonList(A)).get(id("Code")));
        assertTrue(mDb.getVideoCounts(mContext, Collections.<String>emptyList()).isEmpty());

        // more videos than old SQLite takes arguments
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 1201; i++) many.add("smb://nas/many/" + i + ".mkv");
        mDb.addToCategory(mContext, many, "Many");
        assertEquals(Integer.valueOf(1201), mDb.getVideoCounts(mContext, many).get(id("Many")));
    }

    @Test
    public void theCategoriesOfEveryVideoAreReadWhateverTheirNumber() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < VideoTagsDb.TAGS_PER_READ + 10; i++) many.add("smb://nas/many/" + i + ".mkv");
        mDb.addToCategory(mContext, many, "Many");
        mDb.addToCategory(mContext, many.get(0), "Git");
        Map<String, List<Long>> categories = mDb.getCategoryIds(mContext);
        assertEquals(new HashSet<>(many), categories.keySet());
        assertEquals(new HashSet<>(Arrays.asList(id("Many"), id("Git"))), new HashSet<>(categories.get(many.get(0))));
        assertEquals(Collections.singletonList(id("Many")), categories.get(many.get(many.size() - 1)));
    }

    @Test
    public void theStateOfTheTagsChangesWithThem() {
        String none = mDb.getTagsState(mContext);
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, B, "Code");
        String two = mDb.getTagsState(mContext);
        assertFalse(none.equals(two));
        assertEquals("nothing changed", two, mDb.getTagsState(mContext));
        mDb.addToCategory(mContext, A, "Code");
        String three = mDb.getTagsState(mContext);
        assertFalse(two.equals(three));
        // as many tags as before, but another one
        mDb.removeFromCategory(mContext, A, id("Code"));
        mDb.addToCategory(mContext, A, "Java");
        assertFalse(three.equals(mDb.getTagsState(mContext)));
    }

    @Test
    public void theStateOfTheRefusalsChangesWithThem() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, A, "Code");
        String none = mDb.getRefusedState(mContext);
        VideoTagsDb.Undo undo = mDb.refuse(mContext, Collections.singletonMap(B, Collections.singletonList(id("Git"))));
        String one = mDb.getRefusedState(mContext);
        assertFalse(none.equals(one));
        assertEquals("nothing changed", one, mDb.getRefusedState(mContext));
        mDb.undo(mContext, undo);
        assertEquals(none, mDb.getRefusedState(mContext));
        // as many as before, but another one
        mDb.refuse(mContext, Collections.singletonMap(B, Collections.singletonList(id("Code"))));
        assertFalse(one.equals(mDb.getRefusedState(mContext)));
    }

    /** @return every tag with by_rule, and every category taken off a video, as they are in the database */
    private Set<String> stored() {
        Set<String> stored = new HashSet<>();
        mDb.close();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(mContext.getDatabasePath(VideoTagsDb.DATABASE_NAME).getPath(),
                null, SQLiteDatabase.OPEN_READONLY);
             Cursor tags = db.rawQuery("SELECT path, category_id, by_rule FROM video_categories", null);
             Cursor refused = db.rawQuery("SELECT path, category_id FROM video_category_exclusions", null)) {
            while (tags.moveToNext()) stored.add(tags.getString(0) + " in " + tags.getLong(1) + " by " + tags.getInt(2));
            while (refused.moveToNext()) stored.add(refused.getString(0) + " not in " + refused.getLong(1));
        }
        return stored;
    }

    private static Map<String, Long> automatic(String path, long categoryId) {
        return Collections.singletonMap(path, categoryId);
    }

    @Test
    public void givingACategoryIsUndoneExactly() {
        mDb.addToCategory(mContext, "smb://nas/other.mkv", "Git");
        mDb.addToCategory(mContext, "smb://nas/other.mkv", "Code");
        mDb.link(mContext, id("Git"), id("Code"), false);
        // A has the category by a rule, B refused the linked one, C has another category
        mDb.addNameMatches(mContext, Collections.singletonMap(id("Git"), Collections.singletonList(A)));
        mDb.addToCategory(mContext, B, "Code");
        mDb.removeFromCategory(mContext, B, id("Code"));
        mDb.addToCategory(mContext, C, "Java");
        Set<String> before = stored();
        VideoTagsDb.Undo undo = mDb.give(mContext, Arrays.asList(A, B, C), id("Git"));
        assertEquals(set("Git", "Code"), categoryNames(A));
        assertEquals(set("Git", "Code"), categoryNames(B));
        assertEquals(set("Git", "Code", "Java"), categoryNames(C));
        assertTrue(mDb.getRulePaths(mContext, id("Git")).isEmpty());
        mDb.undo(mContext, undo);
        assertEquals(before, stored());
    }

    @Test
    public void undoLeavesWhatElseChangedInTheMeantime() {
        mDb.addToCategory(mContext, B, "Git");
        VideoTagsDb.Undo undo = mDb.give(mContext, Collections.singletonList(A), id("Git"));
        mDb.addToCategory(mContext, A, "Java");
        mDb.undo(mContext, undo);
        assertEquals(set("Java"), categoryNames(A));
        assertEquals(set("Git"), categoryNames(B));
    }

    @Test
    public void theDecidedVideosOfACategoryAreTheOnesInItAndTheRefusedOnes() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, B, "Code");
        mDb.refuse(mContext, Collections.singletonMap(B, Collections.singletonList(id("Git"))));
        assertEquals(new HashSet<>(Arrays.asList(A, B)), mDb.findDecidedPaths(mContext, id("Git")));
        assertEquals(Collections.singleton(B), mDb.findDecidedPaths(mContext, id("Code")));
        mDb.removeFromCategory(mContext, B, id("Code"));
        mDb.addToCategory(mContext, C, "Code");
        assertEquals(Collections.singleton(C), mDb.findDecidedPaths(mContext, id("Code")));
    }

    @Test
    public void refusedCategoriesAreRememberedAndCanBeUndone() {
        mDb.addToCategory(mContext, B, "Git");
        mDb.addToCategory(mContext, B, "Code");
        Set<String> before = stored();
        VideoTagsDb.Undo undo = mDb.refuse(mContext, Collections.singletonMap(A, Arrays.asList(id("Git"), id("Code"))));
        assertEquals(Collections.singletonMap(A, new HashSet<>(Arrays.asList(id("Git"), id("Code")))), mDb.getRefused(mContext));
        // no rule gives it any more
        assertEquals(0, mDb.addNameMatches(mContext, Collections.singletonMap(id("Git"), Collections.singletonList(A))));
        assertEquals(set("Git", "Code"), categoryNames(B));
        mDb.undo(mContext, undo);
        assertEquals(before, stored());
    }

    @Test
    public void refusingACategoryTheVideoHasByNowDoesNothing() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.refuse(mContext, Collections.singletonMap(A, Collections.singletonList(id("Git"))));
        assertEquals(set("Git"), categoryNames(A));
        assertTrue(mDb.getRefused(mContext).isEmpty());
    }

    @Test
    public void automaticCategoriesGoOnlyToVideosWithoutAny() {
        mDb.addToCategory(mContext, "smb://nas/other.mkv", "Git");
        mDb.addToCategory(mContext, "smb://nas/other.mkv", "Code");
        mDb.link(mContext, id("Git"), id("Code"), false);
        mDb.addToCategory(mContext, B, "Java");
        mDb.refuse(mContext, Collections.singletonMap(C, Collections.singletonList(id("Git"))));
        Map<String, Long> suggested = new HashMap<>();
        for (String path : Arrays.asList(A, B, C)) suggested.put(path, id("Git"));
        suggested.put("smb://nas/gone.mkv", 9999L);
        assertEquals("only A", 1, mDb.addAutomatic(mContext, suggested));
        assertEquals("with the linked one", set("Git", "Code"), categoryNames(A));
        assertEquals(set("Java"), categoryNames(B));
        assertEquals(set(), categoryNames(C));
        assertEquals(set(), categoryNames("smb://nas/gone.mkv"));
        Map<String, List<Long>> automatic = mDb.getAutomatic(mContext);
        assertEquals(set(A), automatic.keySet());
        assertEquals(new HashSet<>(Arrays.asList(id("Git"), id("Code"))), new HashSet<>(automatic.get(A)));
    }

    @Test
    public void aLinkKeepsAutomaticCategoriesApartFromTheUsers() {
        mDb.addToCategory(mContext, B, "Git");
        mDb.addToCategory(mContext, "smb://nas/other.mkv", "Code");
        mDb.addAutomatic(mContext, automatic(A, id("Git")));
        mDb.link(mContext, id("Git"), id("Code"), false);
        assertEquals(set("Git", "Code"), categoryNames(A));
        assertEquals(set("Git", "Code"), categoryNames(B));
        assertEquals("both are automatic for A, none for B", set(A), mDb.getAutomatic(mContext).keySet());
        assertEquals(2, mDb.getAutomatic(mContext).get(A).size());
        // once the user gives A the first one, the linked one is the user's too
        mDb.addToCategory(mContext, A, "Git");
        assertTrue(mDb.getAutomatic(mContext).isEmpty());
    }

    @Test
    public void aCategoryARuleGaveStaysTheRulesNextToAnAutomaticLink() {
        mDb.addToCategory(mContext, B, "Git");
        mDb.addToCategory(mContext, B, "Code");
        mDb.addAutomatic(mContext, automatic(A, id("Git")));
        mDb.addNameMatches(mContext, Collections.singletonMap(id("Code"), Collections.singletonList(A)));
        mDb.link(mContext, id("Git"), id("Code"), false);
        assertEquals(Collections.singletonList(A), mDb.getRulePaths(mContext, id("Code")));
    }

    @Test
    public void keptAutomaticCategoriesAreTheUsers() {
        mDb.addToCategory(mContext, B, "Git");
        mDb.addAutomatic(mContext, automatic(A, id("Git")));
        String state = mDb.getTagsState(mContext);
        mDb.keepAutomatic(mContext, Collections.singletonList(A));
        assertTrue(mDb.getAutomatic(mContext).isEmpty());
        assertEquals(set("Git"), categoryNames(A));
        assertFalse("what the suggestions are made from changed", state.equals(mDb.getTagsState(mContext)));
    }

    @Test
    public void removedAutomaticCategoriesAreNotGivenAgain() {
        mDb.addToCategory(mContext, B, "Git");
        mDb.addAutomatic(mContext, automatic(A, id("Git")));
        mDb.removeAutomatic(mContext, Arrays.asList(A, B));
        assertEquals(set(), categoryNames(A));
        assertEquals("the user's stay", set("Git"), categoryNames(B));
        assertEquals(0, mDb.addAutomatic(mContext, automatic(A, id("Git"))));
        assertEquals(set(A), mDb.getRefused(mContext).keySet());
    }

    @Test
    public void whatBecomesOfAutomaticCategoriesCanBeTakenBack() {
        mDb.addToCategory(mContext, B, "Git");
        mDb.addAutomatic(mContext, automatic(A, id("Git")));
        mDb.undo(mContext, mDb.keepAutomatic(mContext, Arrays.asList(A, B)));
        assertEquals("to check again, only A", set(A), mDb.getAutomatic(mContext).keySet());
        mDb.undo(mContext, mDb.removeAutomatic(mContext, Arrays.asList(A, B)));
        assertEquals(set(A), mDb.getAutomatic(mContext).keySet());
        assertTrue(mDb.getRefused(mContext).isEmpty());
        assertEquals(set("Git"), categoryNames(B));
    }

    @Test
    public void manyVideosAtOnce() {
        List<String> many = new ArrayList<>();
        Map<String, Long> suggested = new HashMap<>();
        mDb.addToCategory(mContext, B, "Git");
        for (int i = 0; i < 1500; i++) {
            many.add("smb://nas/many/" + i + ".mkv");
            suggested.put(many.get(i), id("Git"));
        }
        VideoTagsDb.Undo undo = mDb.give(mContext, many, id("Git"));
        assertEquals(1501, inCategory(id("Git")).size());
        mDb.undo(mContext, undo);
        assertEquals(set(B), inCategory(id("Git")));
        assertEquals(1500, mDb.addAutomatic(mContext, suggested));
        mDb.removeAutomatic(mContext, many);
        assertEquals(set(B), inCategory(id("Git")));
    }
}
